package com.zillit.automation.tests;

import com.zillit.automation.core.DeviceUser;
import com.zillit.automation.core.KitState;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.pages.TimecardPage;
import com.zillit.automation.pages.TimecardPage.AssignedRow;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.zillit.automation.core.WebSteps.step;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tools → TIME CARD: "All weeks" assignment, the Assigned Time Cards order, the
 * completer's auto-save and the Review Inbox's whole-week return and approve — the
 * user's 22 Nov spec (web TC-46 / TC-47, iOS ITC-37 / ITC-38 / ITC-39), on the run's
 * review week W3 ({@link TimecardRun}: the run's second counter number m, 1 + 2m weeks
 * back). The web uses "All weeks" for TC-46 and "This week" for TC-47; here the whole-week
 * review runs under the All-weeks assignment, removed at the end (ATC-67).
 *
 * <p>Role slots (whoever is logged in on each device is that slot's user):
 * <ul>
 *   <li>user1 — week owner: assigns ALL their weeks to user3 (from W3's Weekly),
 *       reviews W3 in the Review Inbox, removes the assignment at the end.</li>
 *   <li>user3 — completer: fills W3 in Assigned Time Cards and submits it for review.</li>
 *   <li>user2 — a second owner: assigns their current week ("This week") to user3, so the
 *       Assigned list holds two owners (the order rule's tie-break), and removes it.</li>
 * </ul>
 *
 * <p>Order rule (web, 22 Nov; the user: "alphabetical, older weeks on top"): oldest week
 * first, then the owner's name A → Z. Android sorts by week only (TimecardAssignedActivity
 * .kt:126-128, "EARLIEST week first"), leaving same-week rows in the server's order.
 *
 * <p>Android's labels (code): Review Inbox "Return All to Completer" → "REASON FOR RETURN
 * (ALL DAYS)" → "Return All to Completer" (a blank note gets only the toast "Please enter a
 * reason for the return"), "Approve All Days" with no confirm (the web asks "Confirm &amp;
 * Approve") (TimecardReviewActivity.kt:226-262); the completer's "Submit to {first} for
 * review" → "Submit", "Returned by {owner}", auto-save every 4 s and "Unsaved changes" on
 * Back only while dirty (TimecardCompleterActivity.kt:89-91, 1056-1109).
 *
 * <p>Data: the assignments are recorded in {@code ~/Downloads/zillit-e2e/android-timecard/
 * kit-state.json} and removed by ATC-67 (SWEEP removes any left). W3's filled and approved
 * days stay (nothing in Time Card can be deleted); W3 itself stays a draft. Writes need
 * ZILLIT_ALLOW_DATA_CHANGES=true.
 */
@Order(104)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TimecardReviewTest extends RoleSuiteTest {

    /** The run's weeks are user1's own fresh Draft weeks inside their deal (TimecardRun.pick), read on user1's phone. */
    @org.junit.jupiter.api.BeforeAll
    void timecardWeeksByOwner() {
        TimecardRun.useOwner(() -> phone("user1"), p -> openTool(p, TimecardPage.TOOL_NAMES));
    }

    private boolean allAssigned, secondAssigned, submittedAll, returnedAll;
    /** The web login that plays the second owner when only two phones are connected (ATC-61); null with a third phone. */
    private String webOwner;
    private String returnNote;

    @Override
    protected List<Slot> slots() {
        if (!slotConfigured("user3")) {
            // Two phones (24 Nov, parent session: run Review on the fresh weeks): user2 is the completer; the second owner
            // (ATC-61, user2's week in ATC-62) needs a third phone.
            return List.of(
                    new Slot("user1", "Week owner (crew): assigns all weeks to the completer and reviews them; needs a deal covering earlier weeks"),
                    new Slot("user2", "Completer: fills user1's assigned weeks (user3 when a third phone is set)"));
        }
        return List.of(
                new Slot("user1", "Week owner (crew): assigns all weeks to user3 and reviews them; needs a deal covering earlier weeks"),
                new Slot("user3", "Completer: fills user1's assigned weeks"),
                new Slot("user2", "Second owner: assigns their current week to user3 for the Assigned order"));
    }

    /** The completer: user3 with a third phone, else user2. */
    private String completer() {
        return slotConfigured("user3") ? "user3" : "user2";
    }

    private TimecardPage menu(Phone p) {
        openTool(p, TimecardPage.TOOL_NAMES);
        TimecardPage tc = new TimecardPage(p.driver);
        assertTrue(tc.isHub(Duration.ofSeconds(20)) && tc.waitHubLoaded(Duration.ofSeconds(45)),
                p.slot + ": Time Card's hub should load. Screen: " + tc.describeScreen());
        assertTrue(tc.openMenu(), p.slot + ": \"Menu\" should open");
        return tc;
    }

    /** The slot's Weekly at a week: this week opens directly, an earlier one through History. */
    private TimecardPage week(Phone p, long start) {
        TimecardPage tc = menu(p);
        assertTrue(tc.openWeekly(), p.slot + ": Weekly Time Card should open. Screen: " + tc.describeScreen());
        if (start != TimecardRun.currentWeek()) {
            assertTrue(tc.openWeekViaHistory(start), "History doesn't list " + TimecardPage.weekRange(start) + " for "
                    + p.who().name() + " — " + p.slot + " needs a deal covering it. Screen: " + tc.describeScreen());
        } else {
            assertTrue(TimecardPage.weekRange(start).equals(tc.weekRangeShown()),
                    p.slot + ": Weekly should open on this week, shows " + tc.weekRangeShown());
        }
        return tc;
    }

    private void leave(TimecardPage tc) {
        for (int i = 0; i < 3; i++) tc.leaveWeeklyDiscarding();
    }

    private static String first(DeviceUser u) {
        return u.name().split("\\s+")[0];
    }

    // ---- kit-state: the assignments this suite makes (put back by ATC-67 / SWEEP) ----

    @SuppressWarnings("unchecked")
    private static Map<String, Object> assignments() {
        Object a = KitState.read(TimecardRun.KIT).get("assignments");
        return a instanceof Map<?, ?> m ? new LinkedHashMap<>((Map<String, Object>) m) : new LinkedHashMap<>();
    }

    private static void recordAssignment(String key, String slot, DeviceUser owner, DeviceUser completer, String scope, long week, boolean removed) {
        Map<String, Object> all = assignments();
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("slot", slot);
        rec.put("owner", owner.name());
        rec.put("completer", completer.name());
        rec.put("scope", scope);
        rec.put("week", week);
        rec.put("removed", removed);
        all.put(key, rec);
        KitState.patch(TimecardRun.KIT, Map.of("assignments", all));
    }

    @SuppressWarnings("unchecked")
    private static void recordRemoved(String key, Map<?, ?> rec) {
        Map<String, Object> all = assignments();
        Map<String, Object> copy = new LinkedHashMap<>((Map<String, Object>) rec);
        copy.put("removed", true);
        all.put(key, copy);
        KitState.patch(TimecardRun.KIT, Map.of("assignments", all));
    }

    // ------------------------------------------------------------ SEED

    @Test
    @Order(0)
    @DisplayName("SEED · On the web: user1, user2 and user3 get Time Card Viewing (kept)")
    void seed() {
        requireDataChanges("gives Time Card Viewing on the web");
        web("timecard", "SEED",
                step("ensureViewing", person("user1")),
                step("ensureViewing", person("user2")),
                step("ensureViewing", person(completer())));
        seeded = true;
    }

    // ------------------------------------------------------------ assigning

    @Test
    @Order(1)
    @DisplayName("ATC-60 · user1 assigns ALL weeks to user3 from the review week (+ Assign → user3 → \"All weeks\" → Save assignment): the card lists user3 · All weeks; user3's Menu offers Assigned Time Card")
    void assignAllWeeks() {
        requireDataChanges("opens the run's review week (creates its draft) and assigns all of user1's weeks to user3 (removed in ATC-67)");
        DeviceUser owner = phone("user1").who(), c = phone(completer()).who();
        long wk = TimecardRun.reviewWeek();
        TimecardPage tc = week(phone("user1"), wk);
        if (tc.assigneeListed(c.name()) && tc.hasTextContaining("All weeks", Duration.ofSeconds(2))) {
            System.out.println(">>> " + c.name() + " already holds all of " + owner.name() + "'s weeks (an earlier run left it) — kept as this run's");
        } else {
            assertTrue(tc.hasText("Submit week", Duration.ofSeconds(3)), "The review week should be a draft (+ Assign is for draft / "
                    + "rejected weeks), it reads " + tc.bottomStatus() + ". Screen: " + tc.describeScreen());
            assertTrue(tc.assign(c.name(), c.designation(), false),
                    "+ Assign → " + c.name() + " (" + c.designation() + ") → All weeks → Save assignment. Screen: " + tc.describeScreen());
        }
        recordAssignment("user1-all", "user1", owner, c, "all", wk, false);
        assertTrue(tc.assigneeListed(c.name()), "The completer card should list " + c.name() + " with Unassign. Screen: " + tc.describeScreen());
        assertTrue(tc.hasTextContaining("All weeks", Duration.ofSeconds(3)), "The assignee row should read \"… · All weeks\". Screen: "
                + tc.describeScreen());
        assertFalse(tc.hasText("+ Assign", Duration.ofSeconds(1)), "A week fully covered by an assignment offers no more + Assign");
        allAssigned = true;
        leave(tc);

        TimecardPage ct = menu(phone(completer()));
        assertTrue(ct.menuRows().contains("Assigned Time Card"), "user3's Menu should offer \"Assigned Time Card\". Menu: " + ct.menuRows());
    }

    @Test
    @Order(2)
    @DisplayName("ATC-61 · user2 assigns their current week to user3 (\"This week\"): user2's card lists user3")
    void secondOwnerAssigns() {
        requireDataChanges("assigns user2's current week to user3 (removed in ATC-67)");
        if (!slotConfigured("user3")) {
            // Two phones: user2 is the completer, so the web login is the second owner and assigns its own current week to
            // user2 on the web (the web kit's TC-20 steps; parent session, 24 Nov).
            DeviceUser c = phone(completer()).who();
            long wk = TimecardRun.currentWeek();
            List<Object> r = web("timecard", "ATC-61 second owner (web) assigns its week",
                    com.zillit.automation.core.WebSteps.from("./timecard.mjs", "assignMyWeek", person(completer()), wk));
            Map<?, ?> m = !r.isEmpty() && r.get(0) instanceof Map<?, ?> x ? x : Map.of();
            webOwner = String.valueOf(m.get("owner"));
            System.out.println(">>> web second owner " + webOwner + " → " + c.name() + " (This week " + TimecardPage.weekRange(wk) + "): " + m);
            Map<String, Object> all = assignments();
            Map<String, Object> rec = new LinkedHashMap<>();
            rec.put("slot", "web");
            rec.put("owner", webOwner);
            rec.put("completer", c.name());
            rec.put("scope", "this-week");
            rec.put("week", wk);
            rec.put("removed", false);
            all.put("web-this", rec);
            KitState.patch(TimecardRun.KIT, Map.of("assignments", all));
            assertTrue(Boolean.TRUE.equals(m.get("assigned")), "The web login (" + webOwner + ") couldn't assign its week to " + c.name()
                    + ": " + m.get("said") + " · panel \"" + m.get("panel") + "\"");
            secondAssigned = true;
            return;
        }
        DeviceUser owner = phone("user2").who(), c = phone(completer()).who();
        long wk = TimecardRun.currentWeek();
        TimecardPage tc = week(phone("user2"), wk);
        if (!tc.assigneeListed(c.name())) {
            assertTrue(tc.hasText("Submit week", Duration.ofSeconds(3)), "user2's current week should be a draft, it reads "
                    + tc.bottomStatus() + ". Screen: " + tc.describeScreen());
            assertTrue(tc.assign(c.name(), c.designation(), true),
                    "+ Assign → " + c.name() + " → This week → Save assignment. Screen: " + tc.describeScreen());
        }
        recordAssignment("user2-this", "user2", owner, c, "this-week", wk, false);
        assertTrue(tc.assigneeListed(c.name()), "user2's completer card should list " + c.name() + ". Screen: " + tc.describeScreen());
        secondAssigned = true;
        leave(tc);
    }

    @Test
    @Order(3)
    @DisplayName("ATC-62 · user3's Assigned Time Cards lists several of user1's weeks (the review week among them) and user2's week, oldest week first, then the owner A → Z")
    void assignedOrder() {
        boolean second = slotConfigured("user3") || webOwner != null;
        assertTrue(allAssigned && (secondAssigned || !second), "ATC-60 / ATC-61 didn't make both assignments");
        DeviceUser o1 = phone("user1").who();
        String o2name = webOwner != null ? webOwner : phone("user2").who().name();
        TimecardPage ct = menu(phone(completer()));
        assertTrue(ct.openAssigned(), "\"Assigned Time Card\" should open Assigned Time Cards. Screen: " + ct.describeScreen());
        List<AssignedRow> rows = ct.assignedRows();
        System.out.println(">>> Assigned Time Cards (" + rows.size() + "): " + rows);
        String r1 = TimecardPage.weekRange(TimecardRun.reviewWeek()), r2 = TimecardPage.weekRange(TimecardRun.currentWeek());
        assertTrue(rows.stream().anyMatch(r -> r.owner().equalsIgnoreCase(o1.name()) && r.range().equals(r1)),
                "The list should hold " + o1.name() + " · " + r1 + ". Rows: " + rows);
        long mine = rows.stream().filter(r -> r.owner().equalsIgnoreCase(o1.name())).count();
        assertTrue(mine > 1, "\"All weeks\" should give user3 several of " + o1.name() + "'s weeks, the list has " + mine + ". Rows: " + rows);
        if (second) assertTrue(rows.stream().anyMatch(r -> r.owner().equalsIgnoreCase(o2name) && r.range().equals(r2)),
                "The list should hold " + o2name + " · " + r2 + ". Rows: " + rows);
        List<String> wrong = new ArrayList<>();
        boolean tie = false;
        for (int i = 0; i + 1 < rows.size(); i++) {
            AssignedRow a = rows.get(i), b = rows.get(i + 1);
            LocalDate da = TimecardPage.rangeStart(a.range()), db = TimecardPage.rangeStart(b.range());
            if (da == null || db == null) {
                wrong.add("unreadable range: " + a.range() + " / " + b.range());
                continue;
            }
            if (da.isAfter(db)) wrong.add(a + " above the older " + b);
            else if (da.equals(db)) {
                tie = true;
                if (a.owner().toLowerCase(Locale.ROOT).compareTo(b.owner().toLowerCase(Locale.ROOT)) > 0) {
                    wrong.add(a + " above " + b + " (same week: owner A → Z)");
                }
            }
        }
        System.out.println(">>> order check: same-week rows (owner tie-break) present=" + tie + " · out of order=" + wrong);
        screenshot("timecard-assigned-order");
        assertTrue(wrong.isEmpty(), "Assigned Time Cards should list the oldest week first, then the owner A → Z. Out of order: "
                + wrong + ". Android sorts by week only (TimecardAssignedActivity.kt:126-128)");
    }

    // ------------------------------------------------------------ completer

    @Test
    @Order(4)
    @DisplayName("ATC-63 · Auto-save (completer): user3 sets Monday of the review week (SWD, TIME IN 08:00, TIME OUT 18:00), waits and leaves without Save: no \"Unsaved changes\"; reopened, Monday keeps 08:00 / 18:00")
    void completerAutoSave() {
        requireDataChanges("fills Monday of user1's review week as the completer (auto-saved)");
        assertTrue(allAssigned, "ATC-60 didn't assign user1's weeks to user3");
        long wk = TimecardRun.reviewWeek();
        DeviceUser owner = phone("user1").who();
        String range = TimecardPage.weekRange(wk), mon = TimecardPage.dayDate(wk, 0);
        TimecardPage ct = menu(phone(completer()));
        assertTrue(ct.openAssigned() && ct.openAssignedWeek(owner.name(), range),
                "Assigned Time Cards should open " + owner.name() + " · " + range + ". Screen: " + ct.describeScreen());
        assertFalse(ct.anyMoneyShown(), "The completer must not see pay rates");
        assertTrue(ct.setCompleterDayType("MON", mon, "SWD", "SWD"), "Monday's type should be settable to SWD");
        assertTrue(ct.openCompleterDay("MON", mon), "Monday should expand");
        assertTrue(ct.setCompleterTime("TIME IN", 8, 0) && ct.setCompleterTime("TIME OUT", 18, 0), "Monday 08:00–18:00");
        ct.waitAutoSave();
        ct.toolbarBack();
        boolean asked = ct.unsavedPromptShown();
        if (asked) ct.tapDialogButton("Discard");

        ct = menu(phone(completer()));
        assertTrue(ct.openAssigned() && ct.openAssignedWeek(owner.name(), range), "user3 should reopen the week");
        // 24 Nov r13: read "Set → Set" right after reopening, while ATC-64's submit then counted Monday done (its times were
        // kept). 25 Nov 18:2x: read "" → "": the reopened week had another day open, so the old TIME IN / TIME OUT reader (and
        // openCompleterDay's "TIME IN is showing" check) took that day's empty cells, while ATC-66's completer view then showed
        // "MON · 18 May … 08:00 → 18:00". Monday's times are read from Monday's own card (its header row shows "08:00 → 18:00"
        // when folded), from its header to Tuesday's, for up to 8 s: they load a moment after the week opens.
        String tue = TimecardPage.dayDate(wk, 1);
        List<String> times = ct.completerDayTimes("MON", mon, "TUE", tue);
        for (int i = 0; i < 8 && times.size() < 2; i++) {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            times = ct.completerDayTimes("MON", mon, "TUE", tue);
        }
        String in = times.size() > 0 ? times.get(0) : "", out = times.size() > 1 ? times.get(1) : "";
        System.out.println(">>> completer auto-save: Back asked \"Unsaved changes\"=" + asked + " · reopened MON " + in + " → " + out);
        ct.toolbarBack();
        ct.discardIfPrompted();
        assertTrue(!asked && "08:00".equals(in) && "18:00".equals(out), "The completer editor should keep Monday without Save: Back "
                + (asked ? "asked \"Unsaved changes\"" : "didn't ask") + ", reopened Monday reads " + in + " → " + out);
    }

    @Test
    @Order(5)
    @DisplayName("ATC-64 · user3 fills Tuesday and Wednesday (SWD 09:00–17:00) and submits the week to user1 (\"Submit to {first} for review\" → Submit): Submitted for review")
    void completerSubmitsWeek() {
        requireDataChanges("fills and submits user1's review week for review");
        assertTrue(allAssigned, "ATC-60 didn't assign user1's weeks to user3");
        long wk = TimecardRun.reviewWeek();
        DeviceUser owner = phone("user1").who();
        String range = TimecardPage.weekRange(wk);
        TimecardPage ct = menu(phone(completer()));
        assertTrue(ct.openAssigned() && ct.openAssignedWeek(owner.name(), range),
                "Assigned Time Cards should open " + owner.name() + " · " + range + ". Screen: " + ct.describeScreen());
        for (int i = 1; i <= 2; i++) {
            String dow = TimecardPage.DOW[i], date = TimecardPage.dayDate(wk, i);
            assertTrue(ct.setCompleterDayType(dow, date, "SWD", "SWD"), dow + "'s type should be settable to SWD");
            assertTrue(ct.openCompleterDay(dow, date), dow + " should expand");
            assertTrue(ct.setCompleterTime("TIME IN", 9, 0) && ct.setCompleterTime("TIME OUT", 17, 0), dow + " 09:00–17:00");
        }
        ct.waitAutoSave();
        assertTrue(ct.submitForReview(first(owner)), "\"Submit to " + first(owner) + " for review\" → Submit. Screen: " + ct.describeScreen());
        assertTrue(ct.hasTextContaining("Submitted for review", Duration.ofSeconds(15))
                        || ct.hasTextContaining("In review", Duration.ofSeconds(3)),
                "The week's days should be under review. Screen: " + ct.describeScreen());
        submittedAll = true;
        ct.toolbarBack();
        ct.discardIfPrompted();
    }

    // ------------------------------------------------------------ review inbox: whole week

    private TimecardPage inboxWeek() {
        DeviceUser c = phone(completer()).who();
        long wk = TimecardRun.reviewWeek();
        TimecardPage tc = menu(phone("user1"));
        assertTrue(tc.openWeekly(), "Weekly Time Card should open");
        assertTrue(tc.openReviewInbox(), "Review Inbox should open. Screen: " + tc.describeScreen());
        assertTrue(tc.openInboxWeek(c.name(), TimecardPage.shortWeekRange(wk)),
                "The inbox should list " + TimecardPage.shortWeekRange(wk) + " \"By " + c.name() + "\". Screen: " + tc.describeScreen());
        return tc;
    }

    @Test
    @Order(6)
    @DisplayName("ATC-65 · Whole-week reject: user1's Review Inbox → the review week: \"Return All to Completer\" without a note is refused; with one, every day under review reads Returned")
    void returnWholeWeek() {
        requireDataChanges("returns the whole review week to the completer");
        assertTrue(submittedAll, "ATC-64 didn't submit the week for review");
        TimecardPage tc = inboxWeek();
        Map<String, String> before = tc.inboxDayStatuses();
        System.out.println(">>> before Return All: " + before);
        List<String> under = before.entrySet().stream().filter(e -> "Under Review".equals(e.getValue())).map(Map.Entry::getKey).toList();
        assertTrue(under.containsAll(List.of("Monday", "Tuesday", "Wednesday")),
                "Monday–Wednesday should be Under Review. Days: " + before + ". Screen: " + tc.describeScreen());
        assertTrue(tc.returnAll(""), "\"Return All to Completer\" should open REASON FOR RETURN (ALL DAYS). Screen: " + tc.describeScreen());
        assertTrue(tc.returnAllBoxOpen() && !tc.hasText("Approve All Days", Duration.ofSeconds(1)),
                "A whole-week return without a note must be refused (\"Please enter a reason for the return\"): the box stays. Screen: "
                        + tc.describeScreen());
        returnNote = "e2e return all " + TimecardRun.tag() + ": recheck the times";
        assertTrue(tc.returnAll(returnNote), "\"Return All to Completer\" with a note should send");
        Map<String, String> after = tc.inboxDayStatuses();
        boolean gone = after.isEmpty() && (tc.hasText("Not found.", Duration.ofSeconds(2)) || !tc.hasText("Monday", Duration.ofSeconds(1)));
        System.out.println(">>> after Return All: " + (gone ? "the week left the inbox (nothing awaiting)" : after));
        List<String> notReturned = under.stream().filter(d -> !gone && !"Returned".equals(after.get(d))).toList();
        returnedAll = notReturned.isEmpty();
        screenshot("timecard-return-all");
        assertTrue(notReturned.isEmpty(), "Every day under review should read Returned, these don't: " + notReturned + " · " + after);
        assertFalse(!gone && tc.hasText("Approve All Days", Duration.ofSeconds(1)), "Nothing is left to approve after returning the whole week");
        tc.toolbarBack();
        tc.toolbarBack();
        leave(tc);
    }

    @Test
    @Order(7)
    @DisplayName("ATC-66 · Whole-week approve: user3 sees \"Returned by {owner}\" with the note and resubmits; user1's \"Approve All Days\" (no confirm on Android) approves every day: Approved, \"Approved. Will be sent to the producer.\"")
    void approveWholeWeek() {
        requireDataChanges("resubmits the review week and approves all its days");
        assertTrue(returnedAll, "ATC-65 didn't return the whole week");
        long wk = TimecardRun.reviewWeek();
        DeviceUser owner = phone("user1").who();
        String range = TimecardPage.weekRange(wk);
        TimecardPage ct = menu(phone(completer()));
        assertTrue(ct.openAssigned() && ct.openAssignedWeek(owner.name(), range), "user3 should reopen the week");
        assertTrue(ct.scrollToText("Returned by " + owner.name()), "The days should say \"Returned by " + owner.name() + "\". Screen: "
                + ct.describeScreen());
        assertTrue(ct.hasTextContaining(returnNote, Duration.ofSeconds(3)), "user1's note should show: " + returnNote);
        assertTrue(ct.submitForReview(first(owner)), "Every day returned → \"Submit to " + first(owner) + " for review\" again. Screen: "
                + ct.describeScreen());
        assertTrue(ct.hasTextContaining("Submitted for review", Duration.ofSeconds(15)), "The week should be under review again");
        ct.toolbarBack();
        ct.discardIfPrompted();

        TimecardPage tc = inboxWeek();
        Map<String, String> before = tc.inboxDayStatuses();
        System.out.println(">>> before Approve All: " + before);
        List<String> under = before.entrySet().stream().filter(e -> "Under Review".equals(e.getValue())).map(Map.Entry::getKey).toList();
        assertTrue(under.containsAll(List.of("Monday", "Tuesday", "Wednesday")), "The resubmitted days should be Under Review: " + before);
        assertTrue(tc.approveAllDays(), "\"Approve All Days\" should be offered. Screen: " + tc.describeScreen());
        Map<String, String> after = tc.inboxDayStatuses();
        boolean banner = tc.scrollToText("Approved. Will be sent to the producer.");
        System.out.println(">>> after Approve All: " + after + " · banner=" + banner);
        List<String> notApproved = under.stream().filter(d -> !"Approved".equals(after.get(d))).toList();
        List<String> problems = new ArrayList<>();
        if (!notApproved.isEmpty()) problems.add("not Approved: " + notApproved + " · " + after);
        if (!banner && !after.isEmpty()) problems.add("no \"Approved. Will be sent to the producer.\" banner");
        if (tc.hasText("Approve All Days", Duration.ofSeconds(1)) || tc.hasText("Return All to Completer", Duration.ofSeconds(1))) {
            problems.add("the whole-week buttons are still offered");
        }
        screenshot("timecard-approve-all");
        tc.toolbarBack();
        tc.toolbarBack();
        leave(tc);

        if (after.isEmpty()) {
            // The week left the inbox: read the outcome on the completer's side.
            ct = menu(phone(completer()));
            if (ct.openAssigned() && ct.openAssignedWeek(owner.name(), range)) {
                List<String> texts = ct.screenTextsScrolled(8);
                System.out.println(">>> completer view after Approve All: " + texts);
                problems.removeIf(s -> s.startsWith("not Approved"));
                if (!texts.contains("Approved") || texts.contains("In review") || texts.contains("Returned")) {
                    problems.add("the completer's days don't all read Approved: " + texts);
                }
                ct.toolbarBack();
                ct.discardIfPrompted();
            }
        }
        assertTrue(problems.isEmpty(), "\"Approve All Days\" should approve the whole week: " + String.join("; ", problems));
    }

    // ------------------------------------------------------------ put back

    /** Removes one recorded assignment on its owner's device (Unassign → "Remove allowance" → Remove). */
    private String removeAssignment(String key, Map<?, ?> rec) {
        String slot = String.valueOf(rec.get("slot"));
        long wk = rec.get("week") instanceof Number n ? n.longValue() : TimecardRun.currentWeek();
        if ("web".equals(slot)) {
            List<Object> r = web("timecard", "remove the web owner's assignment",
                    com.zillit.automation.core.WebSteps.from("./timecard.mjs", "unassignMyWeek", String.valueOf(rec.get("completer")), wk));
            Map<?, ?> m = !r.isEmpty() && r.get(0) instanceof Map<?, ?> x ? x : Map.of();
            if (!Boolean.TRUE.equals(m.get("removed"))) return "COULDN'T remove " + rec.get("completer") + " from " + rec.get("owner") + "'s week on the web: " + m;
            recordRemoved(key, rec);
            return "removed " + rec.get("completer") + " from " + rec.get("owner") + "'s week on the web (" + m.get("said") + ")";
        }
        Phone p = phone(slot);
        TimecardPage tc = week(p, wk);
        String completer = String.valueOf(rec.get("completer"));
        String said;
        if (!tc.assigneeListed(completer)) {
            said = completer + " no longer listed on " + p.who().name() + "'s " + TimecardPage.weekRange(wk);
        } else {
            // Judged by reopening the week (24 Nov r13: "No completer assigned for this week." wasn't found after Unassign, so
            // whether the removal took was never read).
            boolean tapped = tc.unassign();
            leave(tc);
            tc = week(p, wk);
            boolean gone = !tc.assigneeListed(completer);
            said = gone ? "removed " + completer + " from " + p.who().name() + "'s " + rec.get("scope") + " assignment"
                    : "COULDN'T remove " + completer + " (Unassign " + (tapped ? "tapped and confirmed" : "not completed")
                    + "; still listed after reopening " + TimecardPage.weekRange(wk) + ": " + tc.describeScreen() + ")";
            if (!gone) {
                leave(tc);
                return said;
            }
        }
        recordRemoved(key, rec);
        leave(tc);
        return said;
    }

    @Test
    @Order(8)
    @DisplayName("ATC-67 · user1 removes the All-weeks assignment and user2 theirs (Unassign → \"Remove allowance\" → Remove): \"No completer assigned for this week.\"; user3's list no longer has those weeks")
    void removeAssignments() {
        requireDataChanges("removes the assignments ATC-60 / ATC-61 made");
        Map<String, Object> all = assignments();
        List<String> said = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        for (String key : List.of("user1-all", "user2-this", "web-this")) {
            if (!(all.get(key) instanceof Map<?, ?> rec) || Boolean.TRUE.equals(rec.get("removed"))) continue;
            String s = removeAssignment(key, rec);
            said.add(s);
            if (s.startsWith("COULDN'T")) failed.add(s);
        }
        System.out.println(">>> " + said);
        assertTrue(failed.isEmpty(), String.join("; ", failed));

        DeviceUser o1 = phone("user1").who();
        String o2name = webOwner != null ? webOwner : phone("user2").who().name();
        String r1 = TimecardPage.weekRange(TimecardRun.reviewWeek()), r2 = TimecardPage.weekRange(TimecardRun.currentWeek());
        TimecardPage ct = menu(phone(completer()));
        boolean menuRow = ct.menuRows().contains("Assigned Time Card");
        List<AssignedRow> rows = menuRow && ct.openAssigned() ? ct.assignedRows() : List.of();
        List<AssignedRow> left = rows.stream().filter(r -> (r.owner().equalsIgnoreCase(o1.name()) && r.range().equals(r1))
                || (r.owner().equalsIgnoreCase(o2name) && r.range().equals(r2))).toList();
        System.out.println(">>> after removing: user3 menu row=" + menuRow + " · still listed " + left);
        assertTrue(left.isEmpty(), "The unassigned weeks should leave user3's Assigned Time Cards, still listed: " + left
                + " (the web kit found an unassigned week stays listed — same finding on Android if this fails)");
    }

    /**
     * 24 Nov (parent session): Unassign on user1's "All weeks" assignment left it in place (an app finding, the web kit's TC-46
     * saw the same: 7 of B's weeks stayed assigned to C), and the app unassigns one week at a time
     * (TimecardRepository.unassignCompleter(id, weekStartingMs)). So: read the weeks the completer's Assigned Time Cards lists
     * for user1, unassign each on user1's phone, re-reading the list after each (at most 30). Passes once none is left.
     */
    @Test
    @Order(98)
    @DisplayName("CLEAR · user1's weeks still assigned to the completer (Assigned Time Cards) are unassigned one week at a time on user1's phone until none is left")
    void clearAssignedWeeks() {
        requireDataChanges("removes user1's leftover completer assignments week by week");
        DeviceUser owner = phone("user1").who(), c = phone(completer()).who();
        List<String> done = new ArrayList<>(), stuck = new ArrayList<>();
        for (int round = 0; round < 30; round++) {
            TimecardPage ct = menu(phone(completer()));
            List<AssignedRow> rows = ct.menuRows().contains("Assigned Time Card") && ct.openAssigned() ? ct.assignedRows() : List.of();
            List<String> mine = rows.stream().filter(r -> r.owner().equalsIgnoreCase(owner.name())).map(AssignedRow::range)
                    .filter(r -> stuck.stream().noneMatch(x -> x.startsWith(r + " ("))).toList();
            if (!stuck.isEmpty()) break; // one week that stays listed after its own Unassign is the evidence (24 Nov r14)
            System.out.println(">>> round " + round + ": " + c.name() + " still has " + mine.size() + " of " + owner.name() + "'s weeks " + mine);
            if (mine.isEmpty()) break;
            String range = mine.get(0);
            LocalDate d = TimecardPage.rangeStart(range);
            if (d == null) {
                stuck.add(range + " (range unreadable)");
                continue;
            }
            long wk = d.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli();
            TimecardPage tc = week(phone("user1"), wk);
            String what;
            if (!tc.assigneeListed(c.name())) {
                what = "not listed on the week";
                leave(tc);
            } else {
                boolean tapped = tc.unassign();
                leave(tc);
                TimecardPage again = week(phone("user1"), wk);
                boolean gone = !again.assigneeListed(c.name());
                leave(again);
                what = gone ? "unassigned" : (tapped ? "Unassign tapped and confirmed, still listed after reopening"
                        : "no Unassign offered (status " + again.bottomStatus() + ")");
            }
            System.out.println(">>> " + range + ": " + what);
            if ("unassigned".equals(what)) done.add(range);
            else stuck.add(range + " (" + what + ")");
        }
        System.out.println(">>> cleared " + done + " · left " + stuck);
        if (stuck.isEmpty()) {
            Map<String, Object> all = assignments();
            if (all.get("user1-all") instanceof Map<?, ?> rec) recordRemoved("user1-all", rec);
        }
        assertTrue(stuck.isEmpty(), "Still assigned to " + c.name() + " after Unassign, week by week: " + stuck + " (cleared " + done + ")");
    }

    @Test
    @Order(99)
    @DisplayName("SWEEP · Removes any assignment this suite recorded and didn't remove (kit-state android-timecard → assignments)")
    void sweep() {
        requireDataChanges("removes assignments left by this suite");
        Map<String, Object> all = assignments();
        List<String> said = new ArrayList<>();
        for (Map.Entry<String, Object> e : all.entrySet()) {
            if (!(e.getValue() instanceof Map<?, ?> rec) || Boolean.TRUE.equals(rec.get("removed"))) continue;
            said.add(removeAssignment(e.getKey(), rec));
        }
        System.out.println(">>> SWEEP: " + (said.isEmpty() ? "nothing to put back" : said));
        assertTrue(said.stream().noneMatch(s -> s.startsWith("COULDN'T")), "SWEEP: " + said);
    }
}
