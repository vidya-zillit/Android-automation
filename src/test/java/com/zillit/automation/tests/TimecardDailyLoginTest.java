package com.zillit.automation.tests;

import com.zillit.automation.core.WebSteps;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.pages.TimecardPage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import static com.zillit.automation.core.WebSteps.step;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tools → TIME CARD → Daily Login (the hub) — mirrors the web kit's TC-10 and the
 * iOS kit's ITC-10. user3 (the completer, as on web and iOS) logs in and out for
 * today. The app has no undo, so it records once per user per day: a second run
 * the same day finds "Day complete" and checks both buttons read-only.
 *
 * <p>Privacy first (iOS decision): the hub's default "location on at login" switch
 * is turned off before logging in, and a system location prompt is declined.
 * The hub uses UTC day keys, like the server.
 */
@Order(101)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TimecardDailyLoginTest extends RoleSuiteTest {

    @Override
    protected List<Slot> slots() {
        return List.of(new Slot(completerSlot(), "Completer: records today's Daily Login (user3, or user2 with two phones)"));
    }

    /** The completer: user3 when a third phone is connected, else user2 (24 Nov: two phones, and nothing may be parked). */
    private String completerSlot() {
        return slotConfigured("user3") ? "user3" : "user2";
    }

    @Test
    @Order(0)
    @DisplayName("SEED · On the web: user3 gets Time Card Viewing (kept)")
    void seed() {
        requireDataChanges("gives user3 Time Card Viewing on the web");
        WebSteps.Step[] v = viewingForNonAdmins(completerSlot());
        if (v.length > 0) web("timecard", "SEED", v);
        seeded = true;
    }

    @Test
    @Order(1)
    @DisplayName("ATC-10 · Daily Login (user3): Log In → \"Login recorded\", Log Out → \"Logout recorded\", Day complete; today's Weekly day offers the logged times")
    void dailyLogin() {
        Phone p = phone(completerSlot());
        openTool(p, TimecardPage.TOOL_NAMES);
        TimecardPage tc = new TimecardPage(p.driver);
        assertTrue(tc.isHub(Duration.ofSeconds(20)) && tc.waitHubLoaded(Duration.ofSeconds(45)),
                "Time Card's hub should load. Screen: " + tc.describeScreen());
        assertTrue(!tc.noClockInToday(), "Today's day type needs no clock-in for " + p.who().name() + " — nothing to log");
        String headline = tc.hubHeadline();
        System.out.println(">>> " + p.who().name() + " Daily Login headline: " + headline);

        if (!"Day complete".equals(headline)) {
            requireDataChanges("records today's Daily Login (no undo)");
            tc.turnLocationOff();
            if (tc.hasText("Log In", Duration.ofSeconds(2))) {
                assertTrue(tc.logIn(), "\"Log In\" should be tappable");
                tc.declineLocationPrompt();
                boolean dialog = tc.resultDialog("Login recorded", Duration.ofSeconds(20));
                System.out.println(">>> login result dialog=" + dialog);
                assertTrue(dialog || tc.hasText("Logged in", Duration.ofSeconds(10)),
                        "Log In should be recorded (\"Login recorded\"). Screen: " + tc.describeScreen());
            }
            assertTrue(tc.hasText("Log Out", Duration.ofSeconds(10)), "\"Log Out\" should be enabled after logging in");
            assertTrue(tc.logOut(), "\"Log Out\" should be tappable");
            tc.declineLocationPrompt();
            boolean dialog = tc.resultDialog("Logout recorded", Duration.ofSeconds(20));
            System.out.println(">>> logout result dialog=" + dialog);
            assertTrue(dialog || tc.hasText("Logged out", Duration.ofSeconds(10)),
                    "Log Out should be recorded (\"Logout recorded\"). Screen: " + tc.describeScreen());
            assertTrue(tc.waitHubLoaded(Duration.ofSeconds(20)), "The hub should reload");
        }
        assertEquals("Day complete", tc.hubHeadline(), "Both recorded → \"Day complete\"");
        assertTrue(tc.hasText("Logged in", Duration.ofSeconds(3)) && tc.hasText("Logged out", Duration.ofSeconds(3)),
                "Both buttons read-only: \"Logged in\" / \"Logged out\"");
        assertTrue(!tc.hasText("Log In", Duration.ofSeconds(1)) && !tc.hasText("Log Out", Duration.ofSeconds(1)),
                "No second login or logout the same day");
        screenshot("timecard-daily-login");

        // Today's day on Weekly offers the logged times ("Log in/out" import button).
        requireDataChanges("opens user3's current week, which creates its draft");
        assertTrue(tc.openMenu() && tc.openWeekly(), "Weekly Time Card should open");
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String dow = TimecardPage.DOW[today.getDayOfWeek().getValue() - 1];
        String date = DateTimeFormatter.ofPattern("d MMM", Locale.UK).format(today);
        if (tc.openDay(dow, date)) {
            boolean offered = tc.scrollToText("Log in/out");
            System.out.println(">>> " + dow + " " + date + " day page offers \"Log in/out\"=" + offered);
            assertTrue(offered, "Today's day page should offer the recorded times (\"Log in/out\")");
            tc.backToWeek();
        } else {
            System.out.println(">>> today's card isn't a clock-in day on Weekly (rest / flat day) — import check skipped");
        }
        for (int i = 0; i < 3; i++) tc.leaveWeeklyDiscarding();
    }
}
