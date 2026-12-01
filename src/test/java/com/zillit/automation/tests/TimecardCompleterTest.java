package com.zillit.automation.tests;

import com.zillit.automation.core.WebSteps;
import com.zillit.automation.core.DeviceUser;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.pages.TimecardPage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.Duration;
import java.util.List;

import static com.zillit.automation.core.WebSteps.step;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tools → TIME CARD: completer + owner review — mirrors the web kit's c1-completer
 * (TC-20…23) and the iOS kit's ITC-20…23.
 *
 * <p>Role slots: user1 = week owner (assigns this run's SECOND week, 2 + 2n back,
 * to user3 and reviews the days); user3 = completer (fills it in Assigned Time
 * Cards, rates hidden, and submits it for review). Writes need
 * ZILLIT_ALLOW_DATA_CHANGES=true. The completer editor auto-saves every 4 s and
 * pre-fills from the production report, so it is only opened on the run's week.
 * The case removes the assignment it made (ATC-23); the reviewed days stay.
 */
@Order(102)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TimecardCompleterTest extends RoleSuiteTest {

    /** The run's weeks are user1's own fresh Draft weeks inside their deal (TimecardRun.pick), read on user1's phone. */
    @org.junit.jupiter.api.BeforeAll
    void timecardWeeksByOwner() {
        TimecardRun.useOwner(() -> phone("user1"), p -> openTool(p, TimecardPage.TOOL_NAMES));
    }

    private boolean assigned, submitted, reviewed;
    private String returnNote;

    @Override
    protected List<Slot> slots() {
        return List.of(
                new Slot("user1", "Week owner (crew): assigns a week to user3 and reviews their days"),
                new Slot(completerSlot(), "Completer: fills user1's assigned week (user3, or user2 with two phones)"));
    }

    /** The completer: user3 when a third phone is connected, else user2 (24 Nov: two phones, and nothing may be parked). */
    private String completerSlot() {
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

    private TimecardPage ownerWeek() {
        Phone p = phone("user1");
        TimecardPage tc = menu(p);
        assertTrue(tc.openWeekly(), "Weekly Time Card should open");
        long wk = TimecardRun.completerWeek();
        assertTrue(tc.openWeekViaHistory(wk), "History doesn't list " + TimecardPage.weekRange(wk)
                + " for " + p.who().name() + " — user1 needs a deal covering it. Screen: " + tc.describeScreen());
        return tc;
    }

    private void leave(TimecardPage tc) {
        for (int i = 0; i < 3; i++) tc.leaveWeeklyDiscarding();
    }

    private static String first(DeviceUser u) {
        return u.name().split("\\s+")[0];
    }

    @Test
    @Order(0)
    @DisplayName("SEED · On the web: user1 and user3 get Time Card Viewing (kept)")
    void seed() {
        requireDataChanges("gives Time Card Viewing on the web");
        WebSteps.Step[] v = viewingForNonAdmins("user1", completerSlot());
        if (v.length > 0) web("timecard", "SEED", v);
        seeded = true;
    }

    @Test
    @Order(1)
    @DisplayName("ATC-20 · user1 assigns this run's second week to user3 (\"This week\"); the card lists user3; user3's Menu offers Assigned Time Card")
    void assignWeek() {
        requireDataChanges("assigns this run's second week to user3");
        DeviceUser c = phone(completerSlot()).who();
        TimecardPage tc = ownerWeek();
        assertTrue(tc.hasText("Submit week", Duration.ofSeconds(3)), "The completer week isn't a draft any more: "
                + tc.bottomStatus() + ". Screen: " + tc.describeScreen());
        assertTrue(tc.assign(c.name(), c.designation(), true),
                "Assign → " + c.name() + " (" + c.designation() + ") → This week → Save assignment. Screen: " + tc.describeScreen());
        assertTrue(tc.assigneeListed(c.name()), "The completer card should list " + c.name() + " with Unassign");
        assigned = true;
        leave(tc);

        TimecardPage ct = menu(phone(completerSlot()));
        assertTrue(ct.menuRows().contains("Assigned Time Card"),
                "user3's Menu should offer \"Assigned Time Card\" once assigned. Menu: " + ct.menuRows());
    }

    @Test
    @Order(2)
    @DisplayName("ATC-21 · user3 fills Monday (SWD 08:00–18:00) and Tuesday (SWD 09:00–17:00) of user1's week — no rates shown — and submits them for review")
    void completerFills() {
        requireDataChanges("fills and submits user1's assigned days");
        assertTrue(assigned, "ATC-20 didn't assign the week, so user3 has nothing to fill");
        long wk = TimecardRun.completerWeek();
        DeviceUser owner = phone("user1").who();
        TimecardPage ct = menu(phone(completerSlot()));
        assertTrue(ct.openAssigned(), "\"Assigned Time Card\" should open Assigned Time Cards");
        String range = TimecardPage.weekRange(wk);
        assertTrue(ct.openAssignedWeek(owner.name(), range),
                "Assigned Time Cards should list " + owner.name() + " · " + range + ". Screen: " + ct.describeScreen());
        assertFalse(ct.anyMoneyShown(), "The completer must not see pay rates");

        String mon = TimecardPage.dayDate(wk, 0), tue = TimecardPage.dayDate(wk, 1);
        assertTrue(ct.setCompleterDayType("MON", mon, "SWD", "SWD"), "Monday's type should be settable to SWD");
        assertTrue(ct.openCompleterDay("MON", mon), "Monday should expand");
        assertTrue(ct.setCompleterTime("TIME IN", 8, 0) && ct.setCompleterTime("TIME OUT", 18, 0), "Monday 08:00–18:00");
        assertTrue(ct.setCompleterDayType("TUE", tue, "SWD", "SWD"), "Tuesday's type should be settable to SWD");
        assertTrue(ct.openCompleterDay("TUE", tue), "Tuesday should expand");
        assertTrue(ct.setCompleterTime("TIME IN", 9, 0) && ct.setCompleterTime("TIME OUT", 17, 0), "Tuesday 09:00–17:00");
        ct.waitAutoSave();
        assertTrue(ct.submitForReview(first(owner)), "\"Submit to " + first(owner) + " for review\" → Submit");
        assertTrue(ct.hasTextContaining("Submitted for review", Duration.ofSeconds(15))
                        || ct.hasTextContaining("In review", Duration.ofSeconds(3)),
                "The days should be under review. Screen: " + ct.describeScreen());
        submitted = true;
    }

    @Test
    @Order(3)
    @DisplayName("ATC-22 · user1's Review Inbox: a return needs a note; Tuesday returned with one; Monday approved")
    void ownerReviews() {
        requireDataChanges("returns and approves the completer's days");
        assertTrue(submitted, "ATC-21 didn't submit days for review, so there is nothing to review");
        long wk = TimecardRun.completerWeek();
        DeviceUser c = phone(completerSlot()).who();
        TimecardPage tc = menu(phone("user1"));
        assertTrue(tc.openWeekly(), "Weekly Time Card should open");
        assertTrue(tc.openReviewInbox(), "Review Inbox should open");
        assertTrue(tc.openInboxWeek(c.name(), TimecardPage.shortWeekRange(wk)),
                "The inbox should list the week \"By " + c.name() + "\". Screen: " + tc.describeScreen());

        assertTrue(tc.openInboxDay("Tuesday"), "Tuesday should open");
        assertTrue(tc.returnDay(""), "Return → \"Return to completer\" should be reachable");
        assertTrue(tc.returnBoxOpen(), "A return without a note must be refused (\"Please enter a reason for the return\")");
        returnNote = "e2e return " + TimecardRun.tag() + ": check Tuesday wrap";
        tc.typeInField("What needs to change?", returnNote);
        tc.scrollToText("Return to completer");
        tc.tapText("Return to completer");
        assertTrue(tc.hasText("Returned", Duration.ofSeconds(15)), "Tuesday should read Returned");

        assertTrue(tc.openInboxDay("Monday"), "Monday should open");
        assertTrue(tc.approveDay(), "\"Approve day\" should be offered on Monday");
        assertTrue(tc.hasText("Approved", Duration.ofSeconds(15)), "Monday should read Approved");
        reviewed = true;
        screenshot("timecard-review-inbox");
        tc.toolbarBack();
        tc.toolbarBack();
        leave(tc);
    }

    @Test
    @Order(4)
    @DisplayName("ATC-23 · user3 sees Tuesday \"Returned by …\" with the note; user1 unassigns and user3's list no longer has the week")
    void returnedThenUnassigned() {
        requireDataChanges("removes the assignment");
        assertTrue(reviewed, "ATC-22 didn't review the days");
        long wk = TimecardRun.completerWeek();
        DeviceUser owner = phone("user1").who();
        String range = TimecardPage.weekRange(wk);
        TimecardPage ct = menu(phone(completerSlot()));
        assertTrue(ct.openAssigned() && ct.openAssignedWeek(owner.name(), range), "user3 should reopen the week");
        assertTrue(ct.scrollToText("Returned by " + owner.name()), "Tuesday should say \"Returned by " + owner.name() + "\"");
        assertTrue(ct.hasTextContaining(returnNote, Duration.ofSeconds(3)), "user1's note should show: " + returnNote);
        ct.toolbarBack();
        ct.discardIfPrompted();

        TimecardPage tc = ownerWeek();
        assertTrue(tc.unassign(), "Unassign → the confirm (titled \"Remove allowance\") → Remove");
        assertTrue(tc.scrollToText("No completer assigned for this week."), "The week should have no completer now");
        leave(tc);

        ct = menu(phone(completerSlot()));
        boolean menuRow = ct.menuRows().contains("Assigned Time Card");
        boolean stillListed = menuRow && ct.openAssigned() && ct.assignedLists(owner.name(), range);
        System.out.println(">>> after unassign: user3 menu row=" + menuRow + " week still listed=" + stillListed);
        assertFalse(stillListed, "The unassigned week should leave user3's Assigned Time Cards "
                + "(the web kit found it stays listed there — same finding on Android if this fails)");
    }
}
