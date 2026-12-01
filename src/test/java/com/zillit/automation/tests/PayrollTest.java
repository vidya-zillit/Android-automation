package com.zillit.automation.tests;

import com.zillit.automation.core.KitState;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.pages.PayrollPage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.zillit.automation.core.WebSteps.step;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tools → PAYROLL — mirrors the web kit (zillit_web/e2e/payroll) and the iOS kit
 * (ios-e2e/payroll) for what the Android app has.
 *
 * <p>Android Payroll is READ-ONLY for every role (same as iOS): a landing with one
 * tile, "Producer Board Payroll Status", and the Producer Board (list + a crew
 * member's week). The web workspace (Processing, Run, Journal Ledger, History,
 * Entry Setup) and Production Report Payroll are NOT reachable on Android —
 * Processing / Run / Accountant Payroll / BACS are coded but their tiles are
 * filtered out and the activities aren't exported. So PAY-05, PAY-10…13,
 * PAY-20…24, PAY-30, PAY-31 have no Android case. Nothing here writes data.
 *
 * <p>Role (one device): user1 = any user with Payroll access — the Payroll tool's
 * Viewing, or the Accounts department, or a producer (the landing's own check).
 * The week to look at is the newest week the Time Card kits recorded as
 * approved ({@code ~/Downloads/zillit-e2e/timecard/kit-state.json → approvedWeeks});
 * run a Time Card kit first. With none recorded, the data cases (APAY-03 … 05) use the newest of the last 12
 * weeks that has time cards, and FAIL (never skip) when there is none, saying so.
 *
 * <p>APAY-06 (22 Nov): the Android Time Card run's own week, which TimecardWeeklyTest
 * ATC-42 / ATC-43 lock, then post and pay on the web ({@code ~/Downloads/zillit-e2e/
 * android-timecard/kit-state.json → payrollWeek}), read on the Producer Board — the only
 * Android Payroll screen that shows a week's payroll status. The accountant workspace
 * (Processing, Run, Final Approve &amp; Lock, Mark Paid, Post) isn't reachable on Android:
 * the landing lists only the Producer Board tile (TimecardPayrollLandingActivity.kt:89-92)
 * and the other activities aren't exported (AndroidManifest.xml:1756-1769); those steps
 * run on the web.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PayrollTest extends RoleSuiteTest {

    @Override
    protected List<Slot> slots() {
        return List.of(new Slot("user1",
                "Payroll viewer: the Payroll tool's Viewing, or Accounts department, or a producer"));
    }

    private PayrollPage openLanding() {
        Phone p = phone("user1");
        openTool(p, PayrollPage.TOOL_NAMES);
        PayrollPage pay = new PayrollPage(p.driver);
        assertTrue(pay.isLanding(Duration.ofSeconds(15)),
                "Payroll should open its landing (\"Payroll\" / PAYROLL MANAGEMENT). Screen: " + pay.describeScreen());
        requireRole(!pay.noAccessShown(), p.who().name() + " sees \"" + PayrollPage.NO_ACCESS + "\" (needs the Payroll tool's Viewing)");
        return pay;
    }

    /** How far back the data cases look for a week with time cards (the Time Card suites' weeks are 1–2+2n back). */
    private static final int WEEKS_BACK = 12;

    /** The Producer Board on this week: its UI ("WEEK n" stepper) loaded. Says nothing about crew rows (see stepBackToWeekWithCrew). */
    private PayrollPage openBoard() {
        PayrollPage pay = openLanding();
        assertTrue(pay.openProducerBoard(), "The tile should open the Producer Board. Screen: " + pay.describeScreen());
        assertTrue(pay.waitBoardLoaded(Duration.ofSeconds(45)), "The board's \"WEEK n\" stepper didn't show. Screen: " + pay.describeScreen());
        return pay;
    }

    /** Steps back to the newest week with time cards (up to WEEKS_BACK); FAILS, saying so, when there's none. */
    private void requireWeekWithCrew(PayrollPage pay) {
        String from = pay.weekLabel() + " · " + pay.rangeLabel();
        assertTrue(pay.stepBackToWeekWithCrew(WEEKS_BACK), "No time cards on the Producer Board from " + from + " back to "
                + pay.weekLabel() + " · " + pay.rangeLabel() + " (up to " + WEEKS_BACK + " weeks back): run the Time Card suites first "
                + "(TimecardWeeklyTest submits and approves a week). Screen: " + pay.describeScreen());
    }

    @Test
    @Order(0)
    @DisplayName("SEED · On the web: user1 gets the Payroll tool's Viewing (kept, as on iOS)")
    @SuppressWarnings("unchecked")
    void seed() {
        requireDataChanges("gives user1 Payroll Viewing on the web");
        List<Object> r = web("payroll", "SEED", step("ensureViewing", person("user1")));
        // ensureToolViewing → { before, after } as the web Permission Grid reads them (a project admin reads all on, admin: true).
        Map<String, Object> res = r.isEmpty() || !(r.get(0) instanceof Map<?, ?>) ? Map.of() : (Map<String, Object>) r.get(0);
        Object before = res.get("before");
        Object after = res.get("after");
        System.out.println(">>> web Payroll rights for " + phone("user1").who().name() + ": before " + before + " · after " + after);
        assertTrue(after instanceof Map<?, ?> a && Boolean.TRUE.equals(a.get("Viewing")),
                "After SEED the web should read user1's Payroll Viewing as on: " + res);
        seeded = true;
        // And the phone sees it: Tools → Payroll opens its landing (not "You don't have access …").
        PayrollPage pay = openLanding();
        assertTrue(pay.hasText(PayrollPage.BOARD_TILE, Duration.ofSeconds(5)),
                "With Viewing, user1's Payroll landing should list the Producer Board tile. Screen: " + pay.describeScreen());
        screenshot("payroll-seed-landing");
    }

    @Test
    @Order(1)
    @DisplayName("APAY-01 · Landing: one tile \"Producer Board Payroll Status\"; no accountant workspace or Production Report Payroll")
    void landingHasOnlyTheBoardTile() {
        PayrollPage pay = openLanding();
        assertTrue(pay.hasText(PayrollPage.BOARD_TILE), "The Producer Board tile should be listed. Screen: " + pay.describeScreen());
        List<String> texts = pay.screenTextsScrolled(4);
        System.out.println(">>> Payroll landing: " + texts);
        // Without the screen's texts the "no workspace tile" check below would pass on nothing.
        assertFalse(texts.isEmpty(), "Couldn't read any text on the Payroll landing — check the page load / the text locator");
        assertTrue(texts.contains(PayrollPage.BOARD_TILE), "The landing's texts should include \"" + PayrollPage.BOARD_TILE + "\": " + texts);
        List<String> workspace = PayrollPage.WORKSPACE_TILES.stream().filter(texts::contains).toList();
        assertTrue(workspace.isEmpty(), "Android Payroll is read-only: no workspace tiles expected, found " + workspace);
        if (texts.contains("Override Times") || texts.contains("Approve Days")) {
            System.out.println("!!! FINDING: the tile promises \"Override Times / Approve Days\", which the read-only "
                    + "board doesn't offer (web and iOS say the same).");
        }
        screenshot("payroll-landing");
    }

    @Test
    @Order(2)
    @DisplayName("APAY-02 · Producer Board: WEEK n + range; forward chevron off on this week; back shows \"Go to this week\" and it returns")
    void weekStepper() {
        PayrollPage pay = openBoard();
        assertTrue(pay.hasText(PayrollPage.BOARD_INTRO, Duration.ofSeconds(3)),
                "The read-only intro should show. Screen: " + pay.describeScreen());
        String week = pay.weekLabel();
        String range = pay.rangeLabel();
        System.out.println(">>> board on " + week + " · " + range);
        assertFalse(week.isEmpty(), "\"WEEK n\" should show");
        assertFalse(range.isEmpty(), "The week range \"d MMM – d MMM yyyy\" should show. Screen: " + pay.describeScreen());
        assertFalse(pay.goToThisWeekShown(), "\"Go to this week\" must not show on the current period");
        assertFalse(pay.nextChevronClickable(), "The forward chevron should be disabled on the current period");
        assertFalse(pay.nextWeekChanges(), "The board must not step into a future week");

        assertTrue(pay.previousWeek(), "The back chevron should load the previous week");
        assertTrue(!pay.rangeLabel().equals(range), "The range should change after stepping back");
        assertTrue(pay.goToThisWeekShown(), "\"Go to this week\" should show on an earlier week");
        assertTrue(pay.goToThisWeek(), "\"Go to this week\" should reload the board");
        assertEquals(range, pay.rangeLabel(), "\"Go to this week\" should come back to the current period");
        screenshot("payroll-week-stepper");
    }

    @Test
    @Order(3)
    @DisplayName("APAY-03 · Producer Board: crew grouped by department with status pills; a search that finds nobody")
    void groupsAndSearch() {
        PayrollPage pay = openBoard();
        if (pay.emptyWeekShown()) {
            System.out.println(">>> " + pay.weekLabel() + " reads \"" + PayrollPage.EMPTY_WEEK + "\" — stepping back to a week with time cards");
        }
        requireWeekWithCrew(pay);
        List<String> heads = pay.departmentHeaders();
        List<String> pills = pay.statusPills();
        System.out.println(">>> " + pay.weekLabel() + " · " + pay.rangeLabel() + ": departments " + heads + " · pills " + pills);
        assertFalse(heads.isEmpty(), "Crew should be grouped under UPPERCASE department headers. Screen: " + pay.describeScreen());
        assertFalse(pills.isEmpty(), "Each crew row should carry a status pill. Screen: " + pay.describeScreen());
        pills.stream().filter(s -> s.contains("_")).findFirst().ifPresent(raw ->
                System.out.println("!!! FINDING: unmapped status shown raw on the board: \"" + raw + "\""));
        String query = "zz-no-crew-" + (System.currentTimeMillis() % 100000);
        assertTrue(pay.search(query), "The \"Search crew…\" box should take text");
        assertTrue(pay.noMatchShown(query), "A search that finds nobody should say No crew match “…”. Screen: " + pay.describeScreen());
        pay.search("");
        screenshot("payroll-groups-search");
    }

    @Test
    @Order(4)
    @DisplayName("APAY-04 · A crew member's week (the Time Card kits' newest approved week): pill, KPIs, DAILY BREAKDOWN, no action offered")
    void crewWeekIsReadOnly() {
        PayrollPage pay = openBoard();
        Map<String, Object> wk = KitState.newestWeek("timecard", "approvedWeeks");
        String owner = wk == null ? "" : String.valueOf(wk.get("owner"));
        if (wk != null && wk.get("start") instanceof Number start) {
            String startLabel = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
                    .format(Instant.ofEpochMilli(start.longValue()).atZone(ZoneOffset.UTC));
            System.out.println(">>> kit week " + wk.get("week") + " (" + startLabel + ") owner " + owner);
            boolean found = false;
            for (int i = 0; i < 70 && !found; i++) {
                if (pay.rangeLabel().startsWith(startLabel + " ")) { found = true; break; }
                if (!pay.previousWeek()) break;
            }
            assertTrue(found, "Couldn't step back to the Time Card kits' week starting " + startLabel + " (now on "
                    + pay.rangeLabel() + "; the board anchors on the project's pay-period start day). Screen: " + pay.describeScreen());
            assertTrue(pay.crewListed(owner), "The kit week's owner " + owner + " should be on the board. Screen: "
                    + pay.describeScreen());
            assertTrue(pay.openCrew(owner), "Tapping " + owner + " should open their week");
        } else {
            System.out.println(">>> no approved week recorded by a Time Card kit — opening the first crew row of the newest week with time cards");
            requireWeekWithCrew(pay);
            owner = pay.openFirstCrew();
            assertFalse(owner.isEmpty(), "Couldn't open any crew row on " + pay.rangeLabel() + ". Screen: " + pay.describeScreen());
        }
        assertFalse(pay.hasText("Time Card unavailable.", Duration.ofSeconds(2)),
                owner + "'s week opens on \"Time Card unavailable.\" instead of their week. Screen: " + pay.describeScreen());
        assertTrue(pay.hasText(owner, Duration.ofSeconds(3)), "The detail header should name " + owner);
        List<String> kpis = pay.kpiLabelsShown();
        assertEquals(PayrollPage.KPI_LABELS, kpis, "KPIs BASIC, WORKED, OVERTIME, ALLOWANCES, EST. GROSS. Screen: " + pay.describeScreen());
        assertTrue(pay.isDetail(), "DAILY BREAKDOWN should show");
        assertFalse(pay.daysCount().isEmpty(), "DAILY BREAKDOWN should give \"N days\"");
        assertTrue(pay.weeklyAllowancesSectionShown(), "WEEKLY ALLOWANCES & RENTALS should show");
        List<String> actions = pay.writeActionsShown();
        assertTrue(actions.isEmpty(), "The board is read-only: no write action expected, found " + actions);
        screenshot("payroll-crew-week");
    }

    @Test
    @Order(5)
    @DisplayName("APAY-05 · Day cards: the first worked day is open (CREW CALL · TIME IN / UNIT WRAP · TIME OUT); tapping toggles it; back returns to the list")
    void dayCardsAndBack() {
        PayrollPage pay = openBoard();
        requireWeekWithCrew(pay);
        String who = pay.openFirstCrew();
        assertFalse(who.isEmpty(), "Couldn't open a crew row on " + pay.rangeLabel() + ". Screen: " + pay.describeScreen());
        assertTrue(pay.isDetail(), "No DAILY BREAKDOWN for " + who + ". Screen: " + pay.describeScreen());
        boolean openAtStart = pay.dayTimeBoxShown();
        System.out.println(">>> " + who + ": first worked day open by default=" + openAtStart);
        if (openAtStart) {
            String day = pay.firstTextMatching("(Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday)");
            assertTrue(pay.toggleDay(day), "The day card header should be tappable");
            assertFalse(pay.dayTimeBoxShown(), "Tapping the open day card should close it");
            pay.toggleDay(day);
            assertTrue(pay.dayTimeBoxShown(), "Tapping it again should reopen it");
        } else {
            System.out.println(">>> no worked day in this week (\"No times\") — toggle check skipped");
        }
        pay.toolbarBack();
        assertTrue(pay.hasTextMatching(PayrollPage.WEEK_RX, Duration.ofSeconds(10)) && !pay.isDetail(),
                "Back from the detail should return to the board list. Screen: " + pay.describeScreen());
        screenshot("payroll-day-cards");
    }

    @Test
    @Order(6)
    @DisplayName("APAY-06 · The Time Card run's week, locked and then posted / paid on the web, reads Locked / Posted (or Paid) on the Producer Board; its detail stays read-only")
    void runWeekStatusPill() {
        Object rec = KitState.read("android-timecard").get("payrollWeek");
        assertTrue(rec instanceof Map<?, ?>, "No payroll week recorded by the Time Card suites — TimecardWeeklyTest ATC-42 / ATC-43 "
                + "lock, post and pay the run's week on the web (~/Downloads/zillit-e2e/android-timecard/kit-state.json → payrollWeek)");
        Map<?, ?> wk = (Map<?, ?>) rec;
        long start = ((Number) wk.get("start")).longValue();
        String owner = String.valueOf(wk.get("owner"));
        String status = String.valueOf(wk.get("status"));
        List<String> expected = "locked".equals(status) ? List.of("Locked") : List.of("Posted", "Paid");
        String startLabel = DateTimeFormatter.ofPattern("d MMM", Locale.UK).format(Instant.ofEpochMilli(start).atZone(ZoneOffset.UTC));
        PayrollPage pay = openBoard();
        assertTrue(pay.stepBackTo(startLabel, 80), "The board should step back to the week starting " + startLabel
                + " (it shows " + pay.rangeLabel() + "). Screen: " + pay.describeScreen());
        assertTrue(pay.crewListed(owner), owner + " should be on the board for that week. Screen: " + pay.describeScreen());
        String pill = pay.rowPill(owner);
        System.out.println(">>> board " + pay.rangeLabel() + " · " + owner + " (web: " + status + ") → pill \"" + pill + "\"");
        assertTrue(expected.contains(pill), owner + "'s week is " + status + " on the web, the board's pill reads \"" + pill
                + "\" (expected " + String.join(" / ", expected) + "; the web reads LOCKED / ACCT APPROVED / PAID / POSTED). Screen: "
                + pay.describeScreen());
        assertTrue(pay.openCrew(owner), "Tapping " + owner + " should open their week");
        List<String> actions = pay.writeActionsShown();
        screenshot("payroll-run-week");
        assertTrue(actions.isEmpty(), "The board is read-only: no write action expected, found " + actions);
    }
}
