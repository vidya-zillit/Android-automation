package com.zillit.automation.tests;

import com.zillit.automation.core.DeviceUser;
import com.zillit.automation.core.KitState;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.core.WebSteps;
import com.zillit.automation.pages.TimecardPage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.zillit.automation.core.WebSteps.step;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tools → TIME CARD → Weekly Time Card, the crew's own entries — the user's 22 Nov
 * spec: auto-save, allowances / rentals / extras with their pay rules, and the submit
 * rules (web TC-43…45, iOS ITC-32…34) — then the accountant's side of that submitted
 * week on the web: the crew's note read in Payroll Processing and the pending week sent
 * straight to the Payroll Run (web PAY-42 / PAY-43). All on the run's entries week W4
 * ({@link TimecardRun}: the run's second counter number m, 2 + 2m weeks back), owner user1.
 *
 * <p>Pay rules asserted (the user; the web's formula, 22 Nov): "Daily" is added per day;
 * "3 in 5" pays rate × min(worked days, 3) / 3; "5 Days Week" pays rate × min(worked
 * days, 5) / 5; Day-Off / Holiday / Sick (and an unset day) aren't worked days. The
 * worked days are counted from the week's own day types on screen after each Save, so
 * each check is the formula against what the phone shows. Android's labels (code):
 * the day's "+ Add" sheets "Add allowance" / "Add upgrade / extra" (basis "Daily"), the
 * week card "ALLOWANCES, RENTALS &amp; EXTRAS" "+ Add" → "Allowance" / "Rental" →
 * "5 Days Week" / "3 in 5" (3 in 5 only for rentals), Name "Name — e.g. Standby fee",
 * Rate "Rate — 0.00" (TimecardWeeklyActivity.kt:2655-2836).
 *
 * <p>Found in the code, asserted as the user's rules (the cases FAIL saying what was seen):
 * <ul>
 *   <li>Weekly has no auto-save: every edit waits in buffers for Save, and Back asks
 *       "Unsaved changes" (TimecardWeeklyActivity.kt:193-199, 1822-1830). Only the
 *       completer editor auto-saves (every 4 s) — {@link TimecardReviewTest} ATC-63.</li>
 *   <li>A week-added "5 Days Week" allowance is stored at the full rate (qty 1,
 *       TimecardRepository.appendWeeklyAllowance), and a "3 in 5" rental added from the
 *       week goes onto every working day at the full rate (addEntry's else-branch,
 *       TimecardWeeklyActivity.kt:2700-2712) — only deal-seeded rentals are pro-rated
 *       (TimecardWeeklyMapper.withDealRentals).</li>
 *   <li>The app's own submit check covers shoot days without times only (toast "Add login
 *       &amp; logout on all shoot days …"); the server exempts untouched days (web TC-45's
 *       finding too).</li>
 *   <li>A week-level Allowance offers only "Daily" / "5 Days Week" — "3 in 5" is for rentals
 *       only (TimecardWeeklyActivity.kt:2802-2806; the web offers it for allowances) — ATC-51
 *       records the list.</li>
 * </ul>
 *
 * <p>The web steps (accountant, {@code tools/web-steps/payroll.mjs}, ported from the web
 * kit's e1-rules.spec.js): {@code processingNotes} (Processing → Outstanding → "Outstanding ·
 * {name}" → the week's "W/S dd Mon" card → "View Time Card" → "Timecard Notes — {name}") and
 * {@code sendToRun} (tick the week → "Send 1 to Payroll Run" → "Send to Run"; then the Run
 * row's status and its drawer's notes).
 *
 * <p>Data: nothing here can be deleted. W4 keeps its days, allowances, the rental, the extra
 * and the note; ATC-52 submits it (a submission can't be withdrawn) and ATC-54 sends it to
 * the Payroll Run, Approved (no undo). Writes need ZILLIT_ALLOW_DATA_CHANGES=true. Runs before
 * {@link TimecardReviewTest}, whose "All weeks" assignment would cover W4's days.
 */
@Order(103)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TimecardEntriesTest extends RoleSuiteTest {

    /** The run's weeks are user1's own fresh Draft weeks inside their deal (TimecardRun.pick), read on user1's phone. */
    @org.junit.jupiter.api.BeforeAll
    void timecardWeeksByOwner() {
        TimecardRun.useOwner(() -> phone("user1"), p -> openTool(p, TimecardPage.TOOL_NAMES));
    }

    private static final double DAILY_RATE = 10, EXTRA_RATE = 15, FIVE_RATE = 50, THREE_RATE = 30;

    private boolean entered, submitted;
    private String crewNote;

    @Override
    protected List<Slot> slots() {
        return List.of(new Slot("user1", "Week owner (crew): fills the run's entries week; needs a deal covering it"));
    }

    private String daily() { return "e2e daily " + TimecardRun.tag(); }

    private String extra() { return "e2e extra " + TimecardRun.tag(); }

    private String fiveDays() { return "e2e 5 days " + TimecardRun.tag(); }

    private String threeInFive() { return "e2e 3 in 5 " + TimecardRun.tag(); }

    private static String money(double v) {
        return String.format(Locale.UK, "%,.2f", v);
    }

    private static boolean same(String shown, double expected) {
        double a = TimecardPage.amount(shown);
        return !Double.isNaN(a) && Math.abs(a - expected) < 0.005;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** user1: Menu → Weekly → History → the run's entries week (W4). */
    private TimecardPage entriesWeek() {
        Phone p = phone("user1");
        openTool(p, TimecardPage.TOOL_NAMES);
        TimecardPage tc = new TimecardPage(p.driver);
        assertTrue(tc.isHub(Duration.ofSeconds(20)) && tc.waitHubLoaded(Duration.ofSeconds(45)),
                "Time Card's hub should load. Screen: " + tc.describeScreen());
        assertTrue(tc.openMenu() && tc.openWeekly(), "Menu → Weekly Time Card should open. Screen: " + tc.describeScreen());
        long wk = TimecardRun.entriesWeek();
        assertTrue(tc.openWeekViaHistory(wk), "History doesn't list " + TimecardPage.weekRange(wk) + " for " + p.who().name()
                + " — user1 needs a deal that covers it. Screen: " + tc.describeScreen());
        return tc;
    }

    private void leave(TimecardPage tc) {
        for (int i = 0; i < 3; i++) tc.leaveWeeklyDiscarding();
    }

    @Test
    @Order(0)
    @DisplayName("SEED · On the web: user1 gets Time Card Viewing (kept)")
    void seed() {
        requireDataChanges("gives user1 Time Card Viewing on the web");
        WebSteps.Step[] v = viewingForNonAdmins("user1");
        if (v.length > 0) web("timecard", "SEED", v);
        seeded = true;
    }

    @Test
    @Order(1)
    @DisplayName("ATC-50 · Auto-save (Weekly): user1 changes Monday's day type and doesn't press Save; 8 s later the change is kept (Back doesn't ask, and it's there after reopening)")
    void weeklyAutoSave() {
        requireDataChanges("opens the run's entries week (creates its draft) and changes Monday without pressing Save");
        TimecardPage tc = entriesWeek();
        String before = tc.dayType("MON");
        boolean pendingBefore = tc.hasUnsavedEdits();
        String label = "Day-Off".equals(before) ? "Prep" : "Day-Off";
        String code = "Day-Off".equals(label) ? "REST" : "Prep";
        assertTrue(tc.setDayType("MON", code, label), "Monday's day-type sheet should take " + label + ". Screen: " + tc.describeScreen());
        assertTrue(tc.dayType("MON").startsWith(label), "Monday should now read " + label + ", reads " + tc.dayType("MON"));
        sleep(8000);   // the web auto-saves 2 s after an edit ("Saving…" → "Auto Saved")
        boolean saveOffered = tc.hasUnsavedEdits();
        boolean autoSavedShown = tc.hasTextContaining("Auto Saved", Duration.ofSeconds(1))
                || tc.hasTextContaining("Auto saved", Duration.ZERO);
        tc.toolbarBack();
        boolean asked = tc.unsavedPromptShown();
        if (asked) tc.tapDialogButton("Discard");
        leave(tc);
        System.out.println(">>> auto-save: MON '" + before + "' → '" + label + "' · unsaved before=" + pendingBefore
                + " · after 8 s Save offered=" + saveOffered + " · \"Auto Saved\" shown=" + autoSavedShown + " · Back asked \"Unsaved changes\"=" + asked);

        tc = entriesWeek();
        String after = tc.dayType("MON");
        leave(tc);
        assertTrue(after.startsWith(label), "Weekly didn't auto-save: 8 s after setting MON to " + label + " the bar "
                + (saveOffered ? "still offered Save" : "showed no Save") + (autoSavedShown ? "" : ", nothing said \"Auto Saved\"")
                + (asked ? ", Back asked \"Unsaved changes\" (Save / Discard / Cancel) and after Discard" : ", and after leaving")
                + " the reopened week reads MON '" + after + "' (was '" + before + "'). Android's Weekly keeps every edit in buffers "
                + "until Save (TimecardWeeklyActivity.kt:193-199, 1849-1902)");
    }

    @Test
    @Order(2)
    @DisplayName("ATC-51 · Allowances, rentals, extras: Daily on Monday and Tuesday, a Daily extra on Monday, a \"5 Days Week\" allowance and a \"3 in 5\" rental for the week; totals follow Daily / min(days, 5)/5 / min(days, 3)/3 at 2, 3, 5 and 6 worked days")
    void allowancesFollowTheRules() {
        requireDataChanges("adds allowances, a rental and an extra to the run's entries week and saves (kept)");
        long wk = TimecardRun.entriesWeek();
        TimecardPage tc = entriesWeek();
        for (int i = 0; i < 2; i++) {
            String dow = TimecardPage.DOW[i];
            String date = TimecardPage.dayDate(wk, i);
            assertTrue(tc.setDayType(dow, "SWD", "SWD"), dow + "'s day type should be settable to SWD");
            assertTrue(tc.openDay(dow, date), dow + "'s card should open its day page");
            assertTrue(tc.setMyTime("MY CALL", 8, 0) && tc.setMyTime("MY WRAP", 16, 0), dow + " 08:00 → 16:00");
            assertTrue(tc.openDayAdd("ALLOWANCES") && tc.addCustomEntry("Add allowance", daily(), "10", "Daily"),
                    dow + ": ALLOWANCES + Add → \"Add allowance\" → " + daily() + " · 10 · Daily → Save. Screen: " + tc.describeScreen());
            if (i == 0) {
                assertTrue(tc.openDayAdd("UPGRADES & EXTRAS") && tc.addCustomEntry("Add upgrade / extra", extra(), "15", "Daily"),
                        "MON: UPGRADES & EXTRAS + Add → \"Add upgrade / extra\" → " + extra() + " · 15 · Daily. Screen: " + tc.describeScreen());
            }
            tc.backToWeek();
        }
        List<String> allowanceBases = tc.weekBasisOptions("Allowance", "Add allowance");
        System.out.println(">>> week Allowance bases: " + allowanceBases);
        assertTrue(tc.openWeekAdd("Allowance") && tc.addCustomEntry("Add allowance", fiveDays(), "50", "5 Days Week"),
                "Week + Add → Allowance → " + fiveDays() + " · 50 · 5 Days Week → Save. Screen: " + tc.describeScreen());
        assertTrue(tc.openWeekAdd("Rental") && tc.addCustomEntry("Add rental", threeInFive(), "30", "3 in 5"),
                "Week + Add → Rental → " + threeInFive() + " · 30 · 3 in 5 → Save. Screen: " + tc.describeScreen());
        assertTrue(tc.save(), "Save should store the week's entries. Error: " + tc.errorDialog());
        entered = true;
        leave(tc);

        List<String> problems = new ArrayList<>();
        if (!allowanceBases.contains("3 in 5")) {
            problems.add("a week Allowance can't be \"3 in 5\": its Basis list offers " + allowanceBases
                    + " (\"3 in 5\" is rental-only on Android, TimecardWeeklyActivity.kt:2802-2806; the web offers it for allowances)");
        }
        // Daily: added per day.
        tc = entriesWeek();
        if (tc.openDay("MON", TimecardPage.dayDate(wk, 0))) {
            String allow = tc.sectionTotal("ALLOWANCES"), ext = tc.sectionTotal("UPGRADES & EXTRAS");
            System.out.println(">>> MON ALLOWANCES " + allow + " · UPGRADES & EXTRAS " + ext);
            if (!same(allow, DAILY_RATE)) problems.add("MON's ALLOWANCES reads " + (allow.isEmpty() ? "nothing" : allow) + " for one Daily " + money(DAILY_RATE));
            if (!same(ext, EXTRA_RATE)) problems.add("MON's UPGRADES & EXTRAS reads " + (ext.isEmpty() ? "nothing" : ext) + " for one Daily " + money(EXTRA_RATE));
            tc.backToWeek();
        } else {
            problems.add("MON's card didn't open after Save");
        }
        if (tc.openDay("TUE", TimecardPage.dayDate(wk, 1))) {
            String allow = tc.sectionTotal("ALLOWANCES");
            System.out.println(">>> TUE ALLOWANCES " + allow);
            if (!same(allow, DAILY_RATE)) problems.add("TUE's ALLOWANCES reads " + (allow.isEmpty() ? "nothing" : allow) + " for one Daily " + money(DAILY_RATE));
            tc.backToWeek();
        } else {
            problems.add("TUE's card didn't open after Save");
        }
        cappedTotals(tc, problems, "Mon, Tue shoot days");
        leave(tc);

        // More worked days (Prep: a worked day that needs no times), each checked after Save.
        String[][] steps = {{"WED"}, {"THU", "FRI"}, {"SAT"}};
        for (String[] days : steps) {
            tc = entriesWeek();
            boolean ok = true;
            for (String d : days) ok &= tc.setDayType(d, "Prep", "Prep");
            if (!ok || !tc.save()) {
                problems.add("couldn't set " + String.join(", ", days) + " to Prep and Save (" + tc.errorDialog() + ")");
                leave(tc);
                continue;
            }
            leave(tc);
            tc = entriesWeek();
            cappedTotals(tc, problems, "+ " + String.join(", ", days) + " Prep");
            leave(tc);
        }
        assertTrue(problems.isEmpty(), "Allowance / rental / extra totals don't follow the pay rules: " + String.join("; ", problems));
    }

    /** The "5 Days Week" and "3 in 5" rows on the week card against the formula, with the week's own worked days. */
    private void cappedTotals(TimecardPage tc, List<String> problems, String step) {
        List<String> types = tc.allDayTypes();
        int worked = TimecardPage.workedDays(types);
        double five = FIVE_RATE * Math.min(worked, 5) / 5.0, three = THREE_RATE * Math.min(worked, 3) / 3.0;
        String fiveShown = tc.weekRowAmount(fiveDays()), threeShown = tc.weekRowAmount(threeInFive());
        System.out.println(">>> " + step + ": days " + types + " → " + worked + " worked · 5 Days Week " + fiveShown
                + " (rule " + money(five) + ") · 3 in 5 " + threeShown + " (rule " + money(three) + ")");
        if (!same(fiveShown, five)) {
            problems.add(step + " (" + worked + " worked days " + types + "): the \"5 Days Week\" " + money(FIVE_RATE) + " allowance shows "
                    + (fiveShown.isEmpty() ? "no row" : fiveShown) + ", the rule gives " + money(five));
        }
        if (!same(threeShown, three)) {
            problems.add(step + " (" + worked + " worked days): the \"3 in 5\" " + money(THREE_RATE) + " rental shows "
                    + (threeShown.isEmpty() ? "no week row (card: " + tc.weekEntriesTexts() + ")" : threeShown) + ", the rule gives " + money(three));
        }
    }

    @Test
    @Order(3)
    @DisplayName("ATC-52 · Submit rules: refused with a shoot day without times; refused with an unfilled (no day type) day; a Holiday and a Day-Off need no times — then \"Submit week\" is accepted (Awaiting approval)")
    void submitRules() {
        requireDataChanges("tries to submit the run's entries week, then submits it (a submission can't be withdrawn)");
        assertTrue(entered, "ATC-51 didn't fill the week");
        TimecardPage tc = entriesWeek();
        // 1. A shoot day without times (Saturday SWD, no My Call / My Wrap).
        assertTrue(tc.setDayType("SAT", "SWD", "SWD"), "Saturday's day type should be settable to SWD");
        assertTrue(tc.save(), "Save should store Saturday. Error: " + tc.errorDialog());
        String first = tc.submitWeekWithin(Duration.ofSeconds(8));
        System.out.println(">>> submit with SAT SWD and no times → " + first);
        assertTrue("Submit week".equals(first) || first.startsWith("ERROR"),
                "Submit must be refused while SAT is a shoot day without My Call / My Wrap, but the bar reads '" + first
                        + "'. Screen: " + tc.describeScreen());
        assertTrue(tc.statusIs("Draft"), "The week should still be a Draft. Screen: " + tc.describeScreen());

        // 2. A Holiday needs no times; an unfilled day (no day type) must still stop the submit.
        assertTrue(tc.setDayType("SAT", "Holiday", "Holiday"), "Saturday's day type should be settable to Holiday");
        String sun = tc.dayType("SUN");
        assertTrue(tc.save(), "Save should store the Holiday. Error: " + tc.errorDialog());
        if (sun.isEmpty() || "—".equals(sun)) {
            String second = tc.submitWeekWithin(Duration.ofSeconds(8));
            System.out.println(">>> submit with SUN unfilled → " + second);
            boolean refused = "Submit week".equals(second) || second.startsWith("ERROR");
            String screen = tc.describeScreen();
            if (!refused) {
                submitted = second.equals("Awaiting approval") || second.equals("Submitted");
                leave(tc);
            }
            assertTrue(refused, "Submit must be refused while SUN is unfilled (no day type), but it was accepted: the bar reads '"
                    + second + "' (the week is now submitted; the Holiday Saturday needed no times). The app checks only shoot days "
                    + "without times (TimecardWeeklyActivity.kt:1788-1814) and the server exempts untouched days. Screen: " + screen);
        } else {
            System.out.println(">>> SUN already reads '" + sun + "' (filled when the week opened) — no unfilled day left to try");
        }

        // 3. Sunday Day-Off (no times): every day filled → accepted.
        assertTrue(tc.setDayType("SUN", "REST", "Day-Off"), "Sunday's day type should be settable to Day-Off");
        // The app refuses Submit while any shoot day has no login / logout (25 Nov 05:4x: "All shoot days (SWD / CWD / SCWD)
        // must … have login/logout recorded"): a weekday ATC-51 left as a shoot day without times becomes Day-Off.
        boolean changed = false;
        for (String d : java.util.List.of("MON", "TUE", "WED", "THU", "FRI")) {
            String t = tc.dayType(d);
            if (!t.matches("(?i)^(SWD|CWD|SCWD).*")) continue;
            if (tc.dayCardTexts(d).stream().anyMatch(x -> x.matches("\\d{1,2}:\\d{2}"))) continue;
            assertTrue(tc.setDayType(d, "REST", "Day-Off"), d + " (a shoot day without times) should be settable to Day-Off");
            changed = true;
        }
        if (changed) assertTrue(tc.save(), "Save should store the days. Error: " + tc.errorDialog());
        String status = tc.submitWeek();
        System.out.println(">>> submit with SAT Holiday, SUN Day-Off → " + status);
        submitted = status.equals("Awaiting approval") || status.equals("Submitted");
        String screen = tc.describeScreen();
        List<String> types = tc.allDayTypes();
        leave(tc);
        assertFalse(status.startsWith("ERROR"), "Submit was refused with a Holiday and a Day-Off without times: " + status + " · days " + types);
        assertTrue(status.equals("Awaiting approval") || status.equals("Submitted"),
                "With every day filled (Holiday / Day-Off without times) Submit should be accepted, the bar reads '" + status
                        + "' · days " + types + ". Screen: " + screen);
    }

    private static Map<?, ?> first(List<Object> results) {
        return !results.isEmpty() && results.get(0) instanceof Map<?, ?> m ? m : Map.of();
    }

    @Test
    @Order(4)
    @DisplayName("ATC-53 · A crew note the accountant reads: user1 adds a note on the submitted entries week (\"+ Add note\"); on the web, Payroll Processing → Outstanding → \"Outstanding · {name}\" → the week → \"View Time Card\" → \"Timecard Notes — {name}\" shows it")
    void crewNoteInProcessing() {
        requireDataChanges("adds a note to the submitted entries week (notes can't be deleted)");
        assertTrue(submitted, "ATC-52 didn't submit the entries week, so Processing has no pending week to read");
        long wk = TimecardRun.entriesWeek();
        DeviceUser u = phone("user1").who();
        TimecardPage tc = entriesWeek();
        assertTrue(tc.statusIs("Awaiting approval") || tc.statusIs("Submitted"),
                "The entries week should be awaiting approval. Screen: " + tc.describeScreen());
        crewNote = "e2e Android crew note " + TimecardRun.tag();
        assertTrue(tc.openAddNote(), "\"+ Add note\" should open \"Add a note\" on the submitted week. Screen: " + tc.describeScreen());
        assertTrue(tc.typeNote(crewNote), "The note field should take text");
        tc.tapAddNoteButton();
        assertTrue(tc.noteListed(crewNote), "The note should be listed under NOTES. Screen: " + tc.describeScreen());
        leave(tc);

        Map<?, ?> r = first(web("payroll", "ATC-53 Processing notes " + TimecardRun.ymd(wk, 0),
                WebSteps.from("./payroll.mjs", "processingNotes", "a", u.name(), u.designation(), wk)));
        System.out.println(">>> Processing → " + r);
        assertTrue(String.valueOf(r.get("notes")).contains(crewNote), "Payroll Processing → Outstanding → the week of "
                + TimecardRun.ymd(wk, 0) + " (\"" + r.get("card") + "\") → View Time Card → notes should show \"" + crewNote
                + "\", it shows: " + r.get("notes"));
    }

    @Test
    @Order(5)
    @DisplayName("ATC-54 · The web sends the pending entries week straight to the Payroll Run (Outstanding → tick → \"Send 1 to Payroll Run\" → \"Send to Run\", no undo): the Run row reads Approved and its drawer shows user1's note; user1's week reads Approved and locked")
    void pendingWeekSentToRun() {
        requireDataChanges("sends the submitted entries week to the Payroll Run on the web (no undo)");
        assertTrue(submitted, "ATC-52 didn't submit the entries week, so there is no pending week to send");
        long wk = TimecardRun.entriesWeek();
        DeviceUser u = phone("user1").who();
        Map<?, ?> r = first(web("payroll", "ATC-54 send to Payroll Run " + TimecardRun.ymd(wk, 0),
                WebSteps.from("./payroll.mjs", "sendToRun", "a", u.name(), u.designation(), wk,
                        "e2e " + TimecardRun.tag() + ": Android pending week")));
        System.out.println(">>> Send to Run → " + r);
        String status = String.valueOf(r.get("status"));
        KitState.patch(TimecardRun.KIT, Map.of("sentToRun", Map.of("start", wk, "owner", u.name(), "status", status,
                "run", TimecardRun.number())));
        List<String> problems = new ArrayList<>();
        if (!"APPROVED".equalsIgnoreCase(status)) {
            problems.add("the Run row reads \"" + status + "\" after Send to Run (" + r.get("said") + "; card before: \"" + r.get("before") + "\")");
        }
        if (crewNote == null) {
            System.out.println(">>> ATC-53 added no note — the Run drawer's notes aren't checked: " + r.get("notes"));
        } else if (!String.valueOf(r.get("notes")).contains(crewNote)) {
            problems.add("the Run drawer's notes don't show \"" + crewNote + "\": " + r.get("notes"));
        }
        TimecardPage tc = entriesWeek();
        boolean approved = tc.statusIs("Approved");
        String banner = tc.lockedBannerStatus();
        List<String> editable = tc.editableDays();
        System.out.println(">>> phone after Send to Run: Approved pill=" + approved + " · banner='" + banner + "' · editable=" + editable);
        if (!approved && !"approved".equalsIgnoreCase(banner.trim())) {
            problems.add("user1's week doesn't read Approved (pill / banner \"" + banner + "\", bar \"" + tc.bottomStatus() + "\")");
        }
        if (!editable.isEmpty()) problems.add("user1 can still change the approved week (day-type sheet on " + editable + ")");
        String screen = tc.describeScreen();
        leave(tc);
        assertTrue(problems.isEmpty(), String.join("; ", problems) + ". Screen: " + screen);
    }
}
