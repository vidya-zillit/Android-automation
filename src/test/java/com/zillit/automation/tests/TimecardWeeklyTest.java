package com.zillit.automation.tests;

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
import java.util.Map;

import static com.zillit.automation.core.WebSteps.step;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tools → TIME CARD: landing, Weekly Time Card and the Approval Queue — mirrors
 * the web kit's a1-weekly (TC-01…07) and the iOS kit's ITC-01…07 — plus the
 * user's 22 Nov spec on the same week: the production-report fill (ATC-40), a meal
 * (ATC-41), the web's Final Approve &amp; Lock (ATC-42) and posting / paying with
 * History's download (ATC-43).
 *
 * <p>Role slots (whoever is logged in on each device is that slot's user):
 * <ul>
 *   <li>user1 — week owner (crew): fills and submits weeks. Needs earlier weeks it
 *       can fill: a deal that started before them (History lists the deal's weeks;
 *       the web kit's TC-08 gives its owner one).</li>
 *   <li>user2 — approver on Time Card's Default level 1 (the web / iOS SEED adds
 *       them; the server routes a week only to the Default levels). The SEED case does
 *       it on the web (ZILLIT_WEB_PROFILE), with the iOS kit's web steps.</li>
 *   <li>The web login (accountant) publishes the production report and does the
 *       payroll steps (lock, post, pay) — {@code tools/web-steps/timecard.mjs} and
 *       {@code payroll.mjs}, wrapping the web kit's helpers.</li>
 * </ul>
 *
 * <p>Data (user decisions, 20–22 Nov): nothing in Time Card can be deleted, so each
 * run uses this run's week W1 ({@link TimecardRun}: 1 + 2n weeks back, the counter
 * shared with web and iOS). The week is reached through Weekly → History → "View
 * Full Time Card" so the weeks in between are not drafted. Opening Weekly creates
 * the CURRENT week's draft (the app does that on open) and pre-fills from the
 * production report — those pre-fills are DISCARDED when leaving, never saved,
 * except on the run's week where Save is part of the case. What can't be undone
 * stays: the production report for W1's Thursday, the note, the approval, the lock,
 * the posting (one small journal) and the payment. Writes need
 * ZILLIT_ALLOW_DATA_CHANGES=true.
 *
 * <p>Android versus the user's spec (code: Zillit-Android origin/development):
 * <ul>
 *   <li>A production report fills only UNIT CALL / UNIT WRAP on load
 *       (TimecardWeeklyActivity.kt:595-666, "In / Out are NEVER auto-filled"); its
 *       "Production report" button fills My Call / My Wrap only from a report's own
 *       time in / out (:2226-2310) — ATC-40 asserts the web's "Fill from Production
 *       Report → My Call / My Wrap" last.</li>
 *   <li>History has no download for a paid / posted week (the web's "Payslip"): the
 *       expanded card offers only "View Full Time Card" (TimecardMyActivity.kt:379-389).
 *       ATC-43 fails on that, saying so.</li>
 *   <li>"posted" isn't one of Weekly's locked statuses (TimecardWeeklyActivity.kt:109:
 *       approved, locked, paid, final_approved, fully_approved) — ATC-43 checks the
 *       posted week stays read-only.</li>
 *   <li>Notes: "+ Add note" stays on a locked week (:1726; the web says "new notes can
 *       no longer be added") — logged as a finding in ATC-42.</li>
 *   <li>Not on Android: TC-00 / TC-08 / SEED (web setup) and TC-30…32 (Configuration
 *       isn't in the app). Android has no "WEEK n" label (range only).</li>
 * </ul>
 */
@Order(100)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TimecardWeeklyTest extends RoleSuiteTest {

    /** The run's weeks are user1's own fresh Draft weeks inside their deal (TimecardRun.pick), read on user1's phone. */
    @org.junit.jupiter.api.BeforeAll
    void timecardWeeksByOwner() {
        TimecardRun.useOwner(() -> phone("user1"), p -> openTool(p, TimecardPage.TOOL_NAMES));
    }

    /** The production report the web publishes for W1's Thursday: Call Time and Wrap Time only. */
    static final String PR_CALL = "07:00", PR_WRAP = "19:00";

    private static final List<String> DOWS = List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");
    private static final java.util.regex.Pattern HHMM = java.util.regex.Pattern.compile("\\d{1,2}:\\d{2}");

    /**
     * All seven day cards as "DOW · type · [card texts]" (parent session, 25 Nov ~11:55: the 08:02 refusal's screenshot showed
     * MON and TUE only, so every Submit now prints the whole week first).
     */
    private static List<String> weekDump(TimecardPage tc) {
        List<String> out = new ArrayList<>();
        for (String d : DOWS) {
            List<String> texts = tc.dayCardTexts(d);
            out.add(d + " · " + tc.dayType(d) + " · " + texts);
        }
        tc.scrollToTop();
        return out;
    }

    /**
     * Every shoot day (SWD / CWD / SCWD) whose card has no time pair becomes Day-Off (buffered: needs Save). The app refuses
     * Submit while a shoot day has no login / logout (25 Nov 03:39: "Add login & logout on all shoot days before submitting:
     * WED 26 Aug, THU …"). A pill that wasn't found on the first look is read again after scrolling to its card (ATC-03's
     * old loop skipped an unread "" type). Returns the days changed, "DOW (was TYPE)".
     */
    private static List<String> restUntimedShootDays(TimecardPage tc) {
        List<String> changed = new ArrayList<>();
        for (String d : DOWS) {
            String t = tc.dayType(d);
            if (t.isEmpty()) {
                tc.dayCardTexts(d);
                t = tc.dayType(d);
            }
            if (!t.matches("(?i)(SWD|CWD|SCWD)\\b.*")) continue;
            long times = tc.dayCardTexts(d).stream().filter(x -> HHMM.matcher(x.trim()).matches()).count();
            if (times >= 2) continue;
            assertTrue(tc.setDayType(d, "REST", "Day-Off"), d + "'s day type should be settable to Day-Off (was '" + t + "', no times)");
            changed.add(d + " (was " + t + ")");
        }
        return changed;
    }

    /** True when every shoot day in the dump has a time pair on its card (then a refused Submit is the app's). */
    private static boolean everyShootDayTimed(List<String> dump) {
        for (String row : dump) {
            String[] f = row.split(" · ", 3);
            if (f.length < 3 || !f[1].matches("(?i)(SWD|CWD|SCWD)\\b.*")) continue;
            java.util.regex.Matcher m = HHMM.matcher(f[2]);
            int n = 0;
            while (m.find()) n++;
            if (n < 2) return false;
        }
        return true;
    }

    private boolean filled, submitted, rejected, approved, locked;
    private String note;

    @Override
    protected List<Slot> slots() {
        return List.of(
                new Slot("user1", "Week owner (crew): fills and submits weeks; needs a deal covering earlier weeks"),
                new Slot("user2", "Approver: on Time Card's Default approval level 1"));
    }

    private TimecardPage hub(Phone p) {
        openTool(p, TimecardPage.TOOL_NAMES);
        TimecardPage tc = new TimecardPage(p.driver);
        // 24 Nov r9, ATC-01b: user2's Time Card came back on its MENU (left open by an earlier kit), not the hub. Back once.
        for (int i = 0; i < 2 && !tc.isHub(Duration.ofSeconds(i == 0 ? 20 : 8)); i++) {
            if (!tc.hasText("MENU", Duration.ofSeconds(1))) break;
            System.out.println(">>> " + p.slot + ": Time Card opened on its MENU; Back to the hub");
            tc.toolbarBack();
        }
        assertTrue(tc.isHub(Duration.ofSeconds(10)), p.slot + ": Time Card should open on its hub. Screen: " + tc.describeScreen());
        assertTrue(tc.waitHubLoaded(Duration.ofSeconds(45)), p.slot + ": the hub didn't finish loading. Screen: " + tc.describeScreen());
        return tc;
    }

    private TimecardPage menu(Phone p) {
        TimecardPage tc = hub(p);
        assertTrue(tc.openMenu(), p.slot + ": \"Menu\" should open the Menu. Screen: " + tc.describeScreen());
        return tc;
    }

    /** user1: Menu → Weekly → History → this run's week. */
    private TimecardPage ownerWeek() {
        Phone p = phone("user1");
        TimecardPage tc = menu(p);
        assertTrue(tc.openWeekly(), "Weekly Time Card should open. Screen: " + tc.describeScreen());
        long wk = TimecardRun.weeklyWeek();
        assertTrue(tc.openWeekViaHistory(wk), "History doesn't list " + TimecardPage.weekRange(wk) + " for "
                + p.who().name() + " — user1 needs a deal that covers that week (the web kit's TC-08 gives its owner one). Screen: "
                + tc.describeScreen());
        return tc;
    }

    private void leave(TimecardPage tc) {
        for (int i = 0; i < 3; i++) tc.leaveWeeklyDiscarding();
    }

    static Map<?, ?> first(List<Object> results) {
        return !results.isEmpty() && results.get(0) instanceof Map<?, ?> m ? m : Map.of();
    }

    static boolean truthy(Object o) {
        return o != null && !Boolean.FALSE.equals(o) && !"".equals(o) && !"false".equals(String.valueOf(o));
    }

    // ------------------------------------------------------------ SEED (web)

    @Test
    @Order(0)
    @DisplayName("SEED · On the web: user1 and user2 get Time Card Viewing; user2 joins Time Card's Default level 1; user1 holds an Active deal from early January (made through Deal Memo when missing; kept)")
    void seed() {
        requireDataChanges("gives Time Card Viewing and sets the Default level 1 on the web");
        List<WebSteps.Step> seedSteps = new java.util.ArrayList<>(List.of(viewingForNonAdmins("user1", "user2")));
        seedSteps.add(step("addToDefaultLevel1", person("user2")));
        web("timecard", "SEED", seedSteps.toArray(new WebSteps.Step[0]));
        seeded = true;
        // user1 (whoever is logged in) needs an Active deal from early January, or the run's weeks aren't listed and carry
        // no pay (web kit TC-08 / ensureBDeal). Made through Deal Memo when missing (web admin + this phone), then kept.
        List<String> deal = CrewDeal.ensureActive(phone("user1"), (label, steps) -> web("deal-memo", label, steps), this::dealMemoMenu,
                phone("user2"));
        System.out.println(">>> user1's deal: " + String.join(" · ", deal));
    }

    /** Deal Memo's menu on the phone (for the deal precondition). */
    private com.zillit.automation.pages.DealMemoPage dealMemoMenu(Phone p) {
        openTool(p, com.zillit.automation.pages.DealMemoPage.TOOL_NAMES);
        com.zillit.automation.pages.DealMemoPage dm = new com.zillit.automation.pages.DealMemoPage(p.driver);
        assertTrue(dm.waitMenu(Duration.ofSeconds(45)), p.slot + ": Deal Memo should open on its menu. Screen: " + dm.describeScreen());
        return dm;
    }

    // ------------------------------------------------------------ landing

    @Test
    @Order(1)
    @DisplayName("ATC-01 · Landing (user1): Daily Login (headline, Log In / Log Out or no clock-in) and Menu → Weekly Time Card; no Configuration")
    void landingOwner() {
        Phone p = phone("user1");
        TimecardPage tc = hub(p);
        String headline = tc.hubHeadline();
        System.out.println(">>> " + p.who().name() + " hub: headline='" + headline + "' noDealBanner=" + tc.noDealBannerShown());
        assertFalse(headline.isEmpty(), "The hub's Daily Login headline should show. Screen: " + tc.describeScreen());
        assertTrue(tc.loginRowsShown() || tc.noClockInToday(), "Log In / Log Out rows (or \"No clock-in needed today\") expected");
        assertTrue(tc.openMenu(), "\"Menu\" should open the Menu");
        List<String> rows = tc.menuRows();
        System.out.println(">>> user1 menu: " + rows);
        assertTrue(rows.contains("Weekly Time Card"), "Everyone gets \"Weekly Time Card\". Menu: " + rows);
        List<String> texts = tc.screenTexts();
        assertFalse(texts.stream().anyMatch(t -> t.contains("Configuration") || t.contains("Timecard Config")),
                "Configuration isn't on Android (web TC-30…32)");
        screenshot("timecard-landing-owner");
    }

    @Test
    @Order(2)
    @DisplayName("ATC-01b · Landing (user2): Menu also offers \"Approval Queue\" (user2 is an approver)")
    void landingApprover() {
        Phone p = phone("user2");
        TimecardPage tc = menu(p);
        List<String> rows = tc.menuRows();
        System.out.println(">>> user2 menu: " + rows);
        assertTrue(rows.contains("Weekly Time Card"), "Everyone gets \"Weekly Time Card\". Menu: " + rows);
        requireRole(rows.contains("Approval Queue"), p.who().name() + " has no \"Approval Queue\" (Time Card's Default level 1)");
    }

    // ------------------------------------------------------------ weekly

    @Test
    @Order(3)
    @DisplayName("ATC-02 · user1 opens this run's week: its range, seven days, Draft, Submit week / + Assign / + Add note")
    void openRunWeek() {
        requireDataChanges("opens this run's week, which creates its draft");
        TimecardPage tc = ownerWeek();
        long wk = TimecardRun.weeklyWeek();
        System.out.println(">>> run week " + TimecardPage.weekRange(wk) + " bottom='" + tc.bottomStatus() + "'");
        assertTrue(tc.dayCardsShown(), "Seven day cards MON … SUN expected");
        assertTrue(tc.statusIs("Draft") || tc.statusIs("Rejected"),
                "A fresh run week is a Draft. Screen: " + tc.describeScreen());
        assertTrue(tc.hasText("Submit week", Duration.ofSeconds(3)), "\"Submit week\" should be offered on a draft");
        boolean assign = tc.scrollToText("+ Assign");
        if (!assign && tc.hasTextContaining("All weeks", Duration.ofSeconds(1))) {
            fail("Leftover data, not the app: user1's \"All weeks\" completer assignment (the Review suite's, not yet removed) covers "
                    + "this week, so \"+ Assign\" isn't offered");
        }
        assertTrue(assign, "\"+ Assign\" should be offered on a draft");
        assertTrue(tc.scrollToText("+ Add note"), "The owner should see NOTES with \"+ Add note\"");
        screenshot("timecard-run-week");
        leave(tc);
    }

    @Test
    @Order(4)
    @DisplayName("ATC-03 · user1 fills Monday (SWD, My Call 08:00, My Wrap 18:00) and Tuesday (Day-Off); Save; the values stay after reopening")
    void fillMondayTuesday() {
        requireDataChanges("saves Monday and Tuesday of this run's week");
        TimecardPage tc = ownerWeek();
        long wk = TimecardRun.weeklyWeek();
        assertTrue(tc.setDayType("MON", "SWD", "SWD"), "Monday's day type should be settable to SWD");
        assertTrue(tc.openDay("MON", TimecardPage.dayDate(wk, 0)), "Monday's card should open its day page");
        assertTrue(tc.setMyTime("MY CALL", 8, 0), "MY CALL should take 08:00");
        assertTrue(tc.setMyTime("MY WRAP", 18, 0), "MY WRAP should take 18:00");
        tc.backToWeek();
        assertTrue(tc.setDayType("TUE", "REST", "Day-Off"), "Tuesday's day type should be settable to Day-Off");
        // The app refuses Submit while any shoot day has no login / logout (25 Nov 03:39: "Add login & logout on all shoot
        // days before submitting: WED 26 Aug, THU 2…"): every other day still a shoot day becomes Day-Off, so Monday stays
        // the week's one worked day.
        List<String> rested = restUntimedShootDays(tc);
        System.out.println(">>> shoot days without times set to Day-Off: " + rested);
        assertTrue(tc.save(), "Save should store the week (Save button gone). Error: " + tc.errorDialog());
        leave(tc);

        tc = ownerWeek();
        List<String> mon = tc.dayCardTexts("MON");
        List<String> tue = tc.dayCardTexts("TUE");
        System.out.println(">>> after reopen MON " + mon + " | TUE " + tue);
        assertTrue(mon.contains("08:00") && mon.contains("18:00"), "Monday should keep 08:00 → 18:00: " + mon);
        assertTrue(tc.dayType("MON").startsWith("SWD"), "Monday should keep SWD, got " + tc.dayType("MON"));
        assertTrue(tue.contains("Rest day") || tc.dayType("TUE").startsWith("Day-Off"), "Tuesday should keep Day-Off: " + tue);
        filled = true;
        leave(tc);
    }

    @Test
    @Order(5)
    @DisplayName("ATC-04 · Notes: an empty note isn't added; user1's note is listed")
    void notes() {
        requireDataChanges("adds a note to this run's week (notes can't be deleted)");
        TimecardPage tc = ownerWeek();
        assertTrue(tc.openAddNote(), "\"+ Add note\" should open \"Add a note\"");
        tc.tapAddNoteButton();
        assertTrue(tc.addNoteSheetOpen(), "An empty note must be refused (\"Note can't be empty.\"): the sheet stays open");
        note = "e2e note " + TimecardRun.tag();
        assertTrue(tc.typeNote(note), "The note field should take text");
        tc.tapAddNoteButton();
        assertTrue(tc.noteListed(note), "The note should be listed under NOTES. Screen: " + tc.describeScreen());
        leave(tc);
    }

    @Test
    @Order(6)
    @DisplayName("ATC-40 · Production report: the web publishes Thursday's (Call Time 07:00, Wrap Time 19:00 only); user1's Thursday fills UNIT CALL / UNIT WRAP \"Per Production Report\", kept after Save; \"Production report\" → \"Import from Production Report\" → \"Use these times\" fills My Call / My Wrap")
    void productionReportFills() {
        requireDataChanges("publishes a production report for this run's Thursday on the web (kept) and saves its fill");
        long wk = TimecardRun.weeklyWeek();
        String ymd = TimecardRun.ymd(wk, 3);
        String thu = TimecardPage.dayDate(wk, 3);
        // One web login here (decision, 22 Nov): no `approver`, so the report's own approval rules decide; a report that
        // isn't approved / published fails the case with the web's words.
        Map<?, ?> pr = first(web("timecard", "ATC-40 production report " + ymd,
                WebSteps.from("./timecard.mjs", "publishProductionReport", "a", ymd,
                        Map.of("call", PR_CALL, "wrap", PR_WRAP, "name", "e2e Android PR " + ymd + " " + TimecardRun.tag()))));
        System.out.println(">>> production report " + ymd + " → " + pr);
        assertTrue(truthy(pr.get("approved")) && truthy(pr.get("published")), "The web didn't approve and publish the production "
                + "report \"" + pr.get("name") + "\" for " + ymd + " (created=" + pr.get("created") + ", approved=" + pr.get("approved")
                + ", published=" + pr.get("published") + "): " + pr.get("said"));

        TimecardPage tc = ownerWeek();
        assertTrue(tc.openDay("THU", thu), "Thursday's card should open its day page. Screen: " + tc.describeScreen());
        boolean filledCall = tc.waitCellValue("UNIT CALL", PR_CALL, Duration.ofSeconds(15));
        String call = tc.cellValue("UNIT CALL"), wrap = tc.cellValue("UNIT WRAP");
        boolean perReport = tc.hasText("Per Production Report", Duration.ofSeconds(2));
        boolean pending = tc.hasUnsavedEdits();
        System.out.println(">>> THU " + thu + " on open: UNIT CALL " + call + " · UNIT WRAP " + wrap + " · helper=" + perReport + " · unsaved=" + pending);
        // 24 Nov r14: published report, the day page said "Per Production Report", UNIT CALL / WRAP stayed "—": the same app
        // finding as the web kit's TC-41 (B's Weekly said "No Wrap Report or published Production Report for this day yet").
        assertTrue(filledCall && PR_WRAP.equals(wrap), "FINDING (as web TC-41): Thursday's UNIT CALL / UNIT WRAP should come from the report ("
                + PR_CALL + " / " + PR_WRAP + "), read " + call + " / " + wrap + " (report: " + pr + "). Screen: " + tc.describeScreen());
        assertTrue(perReport, "The UNIT cells should say \"Per Production Report\"");
        if (pending) assertTrue(tc.save(), "Save should store the report's fill. Error: " + tc.errorDialog());
        leave(tc);

        tc = ownerWeek();
        assertTrue(tc.openDay("THU", thu), "Thursday's card should open again");
        String keptCall = tc.cellValue("UNIT CALL"), keptWrap = tc.cellValue("UNIT WRAP");
        System.out.println(">>> THU after reopening: UNIT CALL " + keptCall + " · UNIT WRAP " + keptWrap + " · unsaved=" + tc.hasUnsavedEdits());
        assertEquals(PR_CALL + " / " + PR_WRAP, keptCall + " / " + keptWrap, "The report's fill should stay after Save");

        // The day's own button (web: "Prod Report" → "Fill from Production Report" fills My Call / My Wrap).
        String title = tc.openProductionReportImport();
        List<String> sheet = tc.screenTexts();
        System.out.println(">>> \"Production report\" → \"" + title + "\": " + sheet);
        assertTrue(title.startsWith("Import from") && title.contains("Production Report"),
                "\"Production report\" should open \"Import from Production Report\". Screen: " + tc.describeScreen());
        assertTrue(sheet.contains(PR_CALL) && sheet.contains(PR_WRAP), "The sheet should offer the report's 07:00 / 19:00: " + sheet);
        assertTrue(tc.useTheseTimes(), "\"Use these times\" should apply");
        String myCall = tc.cellValue("MY CALL"), myWrap = tc.cellValue("MY WRAP");
        System.out.println(">>> after \"Use these times\": MY CALL " + myCall + " · MY WRAP " + myWrap);
        leave(tc);   // the import is discarded: ATC-41 enters My Call / My Wrap itself
        assertEquals(PR_CALL + " / " + PR_WRAP, myCall + " / " + myWrap, "\"Use these times\" should fill MY CALL / MY WRAP from the "
                + "report (web: Fill from Production Report). Android fills My Call / My Wrap only from a report's own time in / out "
                + "(TimecardWeeklyActivity.kt:2243-2297), and this report has only Call Time and Wrap Time");
    }

    @Test
    @Order(7)
    @DisplayName("ATC-41 · Meal: user1 sets Thursday SWD, My Call 07:00, My Wrap 19:00 and Meal 1 (\"Add meal break\" 13:00–13:30); Save; Thursday's card reads Meals · 1 meal; the Day-Off Tuesday has none")
    void meal() {
        requireDataChanges("saves Thursday of this run's week with a meal");
        long wk = TimecardRun.weeklyWeek();
        String thu = TimecardPage.dayDate(wk, 3);
        TimecardPage tc = ownerWeek();
        assertTrue(tc.setDayType("THU", "SWD", "SWD"), "Thursday's day type should be settable to SWD");
        assertTrue(tc.openDay("THU", thu), "Thursday's card should open its day page");
        assertTrue(tc.setMyTime("MY CALL", 7, 0), "MY CALL should take 07:00");
        assertTrue(tc.setMyTime("MY WRAP", 19, 0), "MY WRAP should take 19:00");
        assertTrue(tc.scrollToText("MEALS") && tc.hasText("MEAL 1 START", Duration.ofSeconds(3)),
                "MEALS should always offer Meal 1. Screen: " + tc.describeScreen());
        assertTrue(tc.addDefaultMeal(), "MEAL 1 START → \"Add meal break\" (13:00 / 13:30) → \"Add meal\". Screen: " + tc.describeScreen());
        assertEquals("13:00 – 13:30", tc.cellValue("MEAL 1 START") + " – " + tc.cellValue("MEAL 1 END"), "Meal 1 on the day page");
        tc.backToWeek();
        assertTrue(tc.save(), "Save should store Thursday and its meal. Error: " + tc.errorDialog());
        leave(tc);

        tc = ownerWeek();
        List<String> thuCard = tc.dayCardTexts("THU");
        List<String> tueCard = tc.dayCardTexts("TUE");
        System.out.println(">>> THU card " + thuCard + " | TUE card " + tueCard);
        assertTrue(thuCard.contains("07:00") && thuCard.contains("19:00"), "Thursday should keep 07:00 → 19:00: " + thuCard);
        assertTrue(thuCard.contains("Meals") && thuCard.contains("1 meal"), "Thursday's card should read Meals · 1 meal: " + thuCard);
        assertTrue(tueCard.contains("Rest day") && !tueCard.contains("Meals"), "A Day-Off has no meals: " + tueCard);
        assertTrue(tc.openDay("THU", thu), "Thursday's card should open again");
        assertEquals("13:00 – 13:30", tc.cellValue("MEAL 1 START") + " – " + tc.cellValue("MEAL 1 END"), "Meal 1 after reopening");
        leave(tc);
    }

    @Test
    @Order(8)
    @DisplayName("ATC-05 · user1 submits the week: Awaiting approval, no Submit week or + Assign; user2's Approval Queue lists it")
    void submit() {
        requireDataChanges("submits this run's week for approval");
        assertTrue(filled, "ATC-03 didn't fill the week, so it can't be submitted");
        TimecardPage tc = ownerWeek();
        List<String> before = weekDump(tc);
        System.out.println(">>> the week before Submit: " + before);
        List<String> rested = restUntimedShootDays(tc);
        if (!rested.isEmpty()) {
            System.out.println(">>> shoot days without times set to Day-Off before Submit: " + rested);
            assertTrue(tc.save(), "Save should store the Day-Off days. Error: " + tc.errorDialog());
            before = weekDump(tc);
            System.out.println(">>> the week after that Save: " + before);
        }
        String status = tc.submitWeek();
        System.out.println(">>> submit → " + status);
        if (status.startsWith("ERROR")) {
            List<String> after = weekDump(tc);
            if (everyShootDayTimed(after)) {
                fail("FINDING: Submit was refused with every shoot day filled (each has its times; the other days are Day-Off / "
                        + "untouched): " + status + " · the 7 days: " + after);
            }
            fail("Submit was refused (a shoot day without times is still on the week): " + status + " · the 7 days: " + after);
        }
        assertTrue(status.equals("Awaiting approval") || status.equals("Submitted"),
                "After Submit the bottom bar should read the status. Got '" + status + "'. Screen: " + tc.describeScreen());
        assertFalse(tc.hasText("Submit week", Duration.ofSeconds(1)), "\"Submit week\" should be gone");
        // The completer card is rebuilt from the week's new status a moment after the bottom bar changes (24 Nov r9: "+ Assign"
        // was read right after Submit, and the failure's page source a little later had none). Wait up to 15 s for it to go.
        boolean assignGone = false;
        for (int i = 0; i < 8 && !assignGone; i++) {
            assignGone = !tc.scrollToText("+ Assign");
            if (!assignGone) {
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        assertTrue(assignGone, "FINDING: \"+ Assign\" is still offered 15 s after Submit (the app hides it once a week is not draft / rejected)");
        submitted = true;
        String owner = phone("user1").who().name();
        leave(tc);

        TimecardPage ap = menu(phone("user2"));
        requireRole(ap.menuRows().contains("Approval Queue"), "user2 has no \"Approval Queue\" (ATC-01b)");
        assertTrue(ap.openApprovalQueue(), "The Approval Queue should load");
        String range = TimecardPage.shortWeekRange(TimecardRun.weeklyWeek());
        assertTrue(ap.queueLists(owner, range), "user2's queue should list " + owner + " · " + range + ". Screen: " + ap.describeScreen());
    }

    @Test
    @Order(9)
    @DisplayName("ATC-06 · user2 rejects it: an empty reason is not accepted; with a reason → Rejected; user1's week reads Rejected and can be resubmitted")
    void reject() {
        requireDataChanges("rejects this run's week");
        assertTrue(submitted, "ATC-05 didn't submit the week, so there is nothing to reject");
        String owner = phone("user1").who().name();
        String range = TimecardPage.shortWeekRange(TimecardRun.weeklyWeek());
        TimecardPage ap = menu(phone("user2"));
        assertTrue(ap.openApprovalQueue(), "The Approval Queue should load");
        assertTrue(ap.openQueueCard(owner, range), "user2 should open " + owner + "'s card");
        assertTrue(ap.reject(""), "Reject → \"Send rejection\" should be reachable");
        // The app sends an empty reason (no check); the server refuses → toast "Couldn't reject". Still pending.
        boolean stillOnDetail = ap.hasText("TOTAL TO APPROVE", Duration.ofSeconds(5));
        if (!stillOnDetail) System.out.println("!!! FINDING: an empty rejection reason left the detail — check the week wasn't rejected without a reason");
        if (stillOnDetail) System.out.println(">>> empty reason refused (the app has no client check; server says no — FINDING: only a \"Couldn't reject\" toast)");
        assertTrue(stillOnDetail, "An empty reason must not reject the week");
        String reason = "e2e reject " + TimecardRun.tag() + ": add Wednesday";
        assertTrue(ap.reject(reason), "Reject with a reason should send");
        assertTrue(ap.onQueueList(), "After rejecting, the queue list should come back. Screen: " + ap.describeScreen());

        TimecardPage tc = ownerWeek();
        assertTrue(tc.statusIs("Rejected"), "user1's week should read Rejected. Screen: " + tc.describeScreen());
        assertTrue(tc.hasText("Submit week", Duration.ofSeconds(3)), "A rejected week can be submitted again");
        List<String> all = tc.screenTextsScrolled(8);
        boolean reasonShown = all.stream().anyMatch(t -> t.contains(reason));
        boolean approverShown = all.stream().anyMatch(t -> t.contains(phone("user2").who().name()));
        System.out.println(">>> owner sees reason=" + reasonShown + " approver=" + approverShown);
        if (!reasonShown) System.out.println("!!! FINDING: Android's Weekly shows the owner no rejection reason or "
                + "approver (web: side panel \"Rejection\"; iOS: the reason and the approver's name).");
        rejected = true;
        leave(tc);
    }

    @Test
    @Order(10)
    @DisplayName("ATC-07 · user1 adds Wednesday (SWD 09:00–17:00) and resubmits; user2 approves (\"Approve £…\"); the week reads Approved and locked")
    void resubmitAndApprove() {
        requireDataChanges("resubmits and approves this run's week");
        assertTrue(rejected, "ATC-06 didn't reject the week, so it can't be resubmitted");
        long wk = TimecardRun.weeklyWeek();
        TimecardPage tc = ownerWeek();
        assertTrue(tc.setDayType("WED", "SWD", "SWD"), "Wednesday's day type should be settable to SWD");
        assertTrue(tc.openDay("WED", TimecardPage.dayDate(wk, 2)), "Wednesday's card should open its day page");
        assertTrue(tc.setMyTime("MY CALL", 9, 0), "MY CALL should take 09:00");
        assertTrue(tc.setMyTime("MY WRAP", 17, 0), "MY WRAP should take 17:00");
        tc.backToWeek();
        assertTrue(tc.save(), "Save should store Wednesday. Error: " + tc.errorDialog());
        if (!restUntimedShootDays(tc).isEmpty()) assertTrue(tc.save(), "Save should store the Day-Off days. Error: " + tc.errorDialog());
        String status = tc.submitWeek();
        if (!(status.equals("Awaiting approval") || status.equals("Submitted"))) {
            List<String> days = weekDump(tc);
            fail((everyShootDayTimed(days) ? "FINDING: " : "") + "Resubmit should be accepted: " + status + " · the 7 days: " + days);
        }
        leave(tc);

        String owner = phone("user1").who().name();
        String range = TimecardPage.shortWeekRange(wk);
        TimecardPage ap = menu(phone("user2"));
        assertTrue(ap.openApprovalQueue(), "The Approval Queue should load");
        assertTrue(ap.openQueueCard(owner, range), "The resubmitted week should be in user2's queue");
        assertTrue(ap.hasTextContaining("Can't be undone after midnight", Duration.ofSeconds(3))
                        || ap.hasTextContaining("Approving sends this timecard to payroll", Duration.ofSeconds(2)),
                "The approve caption should warn it sends the week to payroll");
        assertTrue(ap.approve(), "\"Approve £…\" should approve (no confirmation)");
        assertTrue(ap.onQueueList(), "After approving, the queue list should come back");
        if (ap.queueLists(owner, range) && ap.openQueueCard(owner, range)) {
            boolean chain = ap.scrollToText("APPROVED BY") && ap.hasTextContaining(phone("user2").who().name(), Duration.ofSeconds(2));
            System.out.println(">>> approval detail: APPROVED BY with user2=" + chain + " L1=" + ap.hasText("L1", Duration.ofSeconds(1)));
            ap.toolbarBack();
        }

        tc = ownerWeek();
        assertTrue(tc.statusIs("Approved"), "user1's week should read Approved. Screen: " + tc.describeScreen());
        assertTrue(tc.lockedBannerShown(), "\"This timecard is Approved and locked — it can no longer be edited.\" expected");
        assertFalse(tc.hasText("Submit week", Duration.ofSeconds(1)), "No Submit on an approved week");
        approved = true;
        screenshot("timecard-approved");
        leave(tc);
    }

    // ------------------------------------------------------------ payroll on the web (22 Nov)

    @Test
    @Order(11)
    @DisplayName("ATC-42 · The web locks the approved week (Payroll Run → Final Approve & Lock); user1's week reads \"This timecard is Locked and locked — it can no longer be edited.\": no day-type sheet, times, + Add, Save, Submit week or + Assign")
    void lockedOnTheWeb() {
        requireDataChanges("locks this run's approved week in payroll on the web (kept)");
        assertTrue(approved, "ATC-07 didn't approve the week, so payroll can't lock it");
        long wk = TimecardRun.weeklyWeek();
        String owner = phone("user1").who().name();
        Map<?, ?> lock = first(web("payroll", "ATC-42 Final Approve & Lock " + TimecardRun.ymd(wk, 0),
                WebSteps.from("./payroll.mjs", "lockWeek", "a", owner, wk)));
        System.out.println(">>> lockWeek → " + lock);
        assertTrue(String.valueOf(lock.get("status")).toLowerCase().contains("lock"),
                "The web didn't lock " + owner + "'s week of " + TimecardRun.ymd(wk, 0) + ": " + lock);
        locked = true;
        KitState.patch(TimecardRun.KIT, Map.of("payrollWeek",
                Map.of("start", wk, "owner", owner, "status", "locked", "run", TimecardRun.number())));

        TimecardPage tc = ownerWeek();
        List<String> problems = new ArrayList<>();
        String banner = tc.lockedBannerStatus();
        if (!"locked".equalsIgnoreCase(banner.trim())) {
            problems.add("the banner reads \"" + (banner.isEmpty() ? "nothing" : "This timecard is " + banner + " and locked …")
                    + "\" (expected the Locked status)");
        }
        List<String> editable = tc.editableDays();
        if (!editable.isEmpty()) problems.add("day-type pills still open the sheet on " + editable);
        if (tc.addOfferedOnRow(TimecardPage.WEEK_ENTRIES)) problems.add("ALLOWANCES, RENTALS & EXTRAS still offers + Add");
        if (tc.hasText("Submit week", Duration.ofSeconds(1))) problems.add("\"Submit week\" is offered");
        if (tc.hasText("Save", Duration.ofSeconds(1))) problems.add("\"Save\" is offered");
        if (tc.scrollToText("+ Assign")) problems.add("\"+ Assign\" is offered");
        boolean addNote = tc.scrollToText("+ Add note");
        if (addNote) System.out.println("!!! FINDING: \"+ Add note\" is still offered on the locked week (web: \"This timecard is "
                + "locked — new notes can no longer be added.\"; TimecardWeeklyActivity.kt:1726)");
        tc.scrollToTop();
        if (tc.openDay("MON", TimecardPage.dayDate(wk, 0))) {
            if (tc.cellOpensPicker("MY CALL")) problems.add("Monday's MY CALL still opens the time picker");
            if (tc.addOfferedOnRow("ALLOWANCES")) problems.add("Monday's ALLOWANCES still offers + Add");
            tc.backToWeek();
        } else {
            problems.add("Monday's card didn't open its day page");
        }
        System.out.println(">>> locked week: banner='" + banner + "' editable=" + editable + " problems=" + problems);
        screenshot("timecard-locked");
        String screen = tc.describeScreen();
        leave(tc);
        assertTrue(problems.isEmpty(), "Once payroll locks the week the crew can't change it, but on Android: "
                + String.join("; ", problems) + ". Screen: " + screen);
    }

    @Test
    @Order(12)
    @DisplayName("ATC-43 · The web posts and pays the locked week; Weekly → History lists it Paid / Posted with a download button (the web's \"Payslip\"); the posted week stays read-only")
    void postedAndPaidHistory() {
        requireDataChanges("posts and pays this run's week on the web (one small journal; posted is final)");
        assertTrue(locked, "ATC-42 didn't lock the week, so payroll can't post it");
        long wk = TimecardRun.weeklyWeek();
        String owner = phone("user1").who().name();
        Map<?, ?> pp = first(web("payroll", "ATC-43 post and pay " + TimecardRun.ymd(wk, 0),
                WebSteps.from("./payroll.mjs", "postAndPayWeek", "a", owner, wk, Map.of())));
        System.out.println(">>> postAndPayWeek → " + pp);
        assertTrue(truthy(pp.get("posted")) && truthy(pp.get("paid")),
                "The web didn't post and pay " + owner + "'s week of " + TimecardRun.ymd(wk, 0) + ": " + pp);
        KitState.patch(TimecardRun.KIT, Map.of("payrollWeek",
                Map.of("start", wk, "owner", owner, "status", "posted", "run", TimecardRun.number())));

        TimecardPage tc = menu(phone("user1"));
        assertTrue(tc.openWeekly(), "Weekly Time Card should open");
        List<String> card = tc.historyWeekCard(wk);
        System.out.println(">>> History card " + TimecardPage.weekRange(wk) + ": " + card);
        assertFalse(card.isEmpty(), "History should list " + TimecardPage.weekRange(wk) + ". Screen: " + tc.describeScreen());
        String pill = card.stream().filter(t -> t.matches("(?i)(Paid|Posted|Approved|Locked|Pending|Draft|Rejected|Queried)"))
                .findFirst().orElse("");
        String download = card.stream().filter(t -> t.matches("(?i).*(payslip|download).*")).findFirst().orElse("");
        List<String> problems = new ArrayList<>();
        if (!pill.matches("(?i)paid|posted")) problems.add("History's pill reads \"" + pill + "\" (expected Paid / Posted)");
        if (download.isEmpty()) {
            problems.add("History's card for the paid / posted week offers no download (the web's \"Payslip\"); its texts: " + card
                    + " — Android's History card has only \"View Full Time Card\" (code: TimecardMyActivity.kt:379-389)");
        } else {
            System.out.println(">>> History download button: \"" + download + "\"");
            KitState.patch(TimecardRun.KIT, Map.of("historyDownloadLabel", download));
        }
        if (tc.viewFullFromHistory(wk)) {
            String banner = tc.lockedBannerStatus();
            List<String> editable = tc.editableDays();
            System.out.println(">>> posted week on Weekly: banner='" + banner + "' editable=" + editable);
            if (banner.isEmpty() || !editable.isEmpty()) {
                problems.add("the posted week is editable on Android (banner \"" + banner + "\", day-type sheet on " + editable
                        + ") — \"posted\" isn't one of its locked statuses (code: TimecardWeeklyActivity.kt:109)");
            }
        } else {
            problems.add("History's \"View Full Time Card\" didn't open the week");
        }
        screenshot("timecard-history-paid");
        String screen = tc.describeScreen();
        leave(tc);
        assertTrue(problems.isEmpty(), String.join("; ", problems) + ". Screen: " + screen);
    }
}
