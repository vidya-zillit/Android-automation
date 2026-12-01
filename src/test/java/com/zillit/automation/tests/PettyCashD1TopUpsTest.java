package com.zillit.automation.tests;

import com.zillit.automation.core.Phone;
import com.zillit.automation.core.WebSteps;
import com.zillit.automation.pages.PettyCashPage;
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
import static com.zillit.automation.pages.PettyCashPage.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tools → PETTY CASH EXPENSES → Cash Extension (top-ups) on this run's float — the iOS kit's
 * d1-topups (IPC-30 … IPC-32) and the web kit's PCE-30 / PCE-31 / PCE-33. Fourth class of the chain
 * ({@link PettyCashBaseTest}).
 *
 * <p>Roles: user1 = crew (asks for top-ups). The web accountant marks the 10 topped up and skips the
 * 5 (Top-Ups is accountant-only) — the iOS kit's settleTopUp.
 *
 * <p>Data (web / iOS decisions): user1 asks for 10 (topped up) and then 5 (skipped); neither can be
 * cancelled by the crew.
 *
 * <p>APC-33 (user, 22 Nov): a partial top-up done on the web (amount below the request, a note
 * required) as the holder sees it in Cash Extension ("Partial").
 *
 * <p>Not on Android: Top-Ups itself, the over-the-limit check and doing the Partial top-up (accountant-only
 * — web; the crew request has no limit check). Android differences: the button is "Submit request"
 * (never off; empty fields get EditText error popups instead); Cash Extension takes user1's FIRST
 * collected float (the case checks the sheet's ACTIVE FLOAT is this run's) and lists the top-ups of
 * all user1's floats, newest first, without refreshing live — the cases re-open it.
 */
@Order(113)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PettyCashD1TopUpsTest extends PettyCashBaseTest {

    /** user1's Cash Extension, freshly opened (it loads once). */
    private PettyCashPage extension() {
        PettyCashPage pc = section(phone("user1"), false, CASH_EXTENSION);
        pc.waitCashExtension();
        return pc;
    }

    private Map<String, String> newestCard() {
        List<Map<String, String>> cards = extension().topUpCards();
        System.out.println(">>> user1's top-ups (newest first): " + cards);
        return cards.isEmpty() ? null : cards.get(0);
    }

    /** user1: "＋  Request top up" → the sheet (on this run's float) → amount + reason → "Submit request". Returns whether the empty try kept the sheet. */
    private boolean requestTopUp(String floatRef, String amount, String reason, boolean tryEmpty) {
        PettyCashPage pc = extension();
        assertTrue(pc.topUpFabShown(), "\"" + TOP_UP_FAB + "\" should show with a collected float. Screen: " + pc.describeScreen());
        assertTrue(pc.openTopUpSheet(), "The FAB should open \"" + TOP_UP_TITLE + "\". Screen: " + pc.describeScreen());
        String sheet = String.join(" | ", pc.screenTexts());
        System.out.println(">>> top-up sheet: " + sheet);
        if (!sheet.contains("ACTIVE FLOAT") || !sheet.contains("#" + floatRef)) {
            pc.back();
            fail("The sheet's ACTIVE FLOAT isn't this run's #" + floatRef + " (Cash Extension takes user1's first collected float): " + sheet);
        }
        boolean keptEmpty = true;
        if (tryEmpty) {
            pc.tapSubmitRequest();
            keptEmpty = pc.topUpSheetOpen();
        }
        assertTrue(pc.fillTopUp(amount, reason), "TOP UP AMOUNT / REASON should take text. Screen: " + pc.describeScreen());
        pc.tapSubmitRequest();
        assertTrue(pc.waitTopUpSheetClosed(Duration.ofSeconds(25)), "\"Submit request\" should send it (toast \"Top-up request submitted\", the sheet closes). Screen: "
                + pc.describeScreen());
        return keptEmpty;
    }

    @Test
    @Order(1)
    @DisplayName("APC-30 · user1 asks for a 10 top-up: \"Submit request\" with nothing sends nothing (the sheet stays); 10.00 + reason → the sheet closes; Cash Extension lists £10.00 \"Pending\"")
    void topUpTen() {
        requireDataChanges("user1 asks for a 10 top-up (the crew can't cancel it; the web tops it up in APC-31)");
        String ref = requireCollected();
        boolean keptEmpty = requestTopUp(ref, "10.00", "e2e Android top-up " + run(), true);
        chainPut("topUp10", true);
        Map<String, String> card = newestCard();
        screenshot("petty-cash-topup-pending");
        assertTrue(keptEmpty, "\"Submit request\" with nothing filled must not send: the sheet should stay open");
        assertNotNull(card, "Cash Extension lists no top-up");
        assertEquals(money(10), card.get("amount"), "The newest top-up: " + card);
        assertEquals("Pending", card.get("status"), "The newest top-up: " + card);
        System.out.println(">>> METHOD \"" + card.get("method") + "\"");
    }

    @Test
    @Order(2)
    @DisplayName("APC-31 · On the web the accountant marks the 10 topped up: user1's Cash Extension lists £10.00 \"Completed\"; the float shows TOP-UPS · 1 and Topped Up £10.00")
    void toppedUp() {
        requireDataChanges("the web accountant marks user1's 10 top-up topped up");
        String ref = requireCollected();
        if (!flag("topUp10")) fail("user1's 10 top-up wasn't requested (APC-30)");
        Object w = webSteps("APC-31 Mark topped up", WebSteps.from(MJS, "settleTopUp", 10.0, "mark", crewName())).get(0);
        assertTrue(ok(w), "The web didn't top it up: " + said(w));
        Map<String, String> card = newestCard();
        PettyCashPage pc = floatList(phone("user1"));
        pc.floatRow(ref);
        assertTrue(pc.openFloat(ref), "user1 should open #" + ref + ". Screen: " + pc.describeScreen());
        List<String> detail = pc.floatDetailTexts();
        String topped = pc.valueRightOf("Topped Up");
        screenshot("petty-cash-topup-completed");
        System.out.println(">>> web: " + said(w) + " · newest top-up " + card + " · float " + detail + " · Topped Up " + topped);
        assertNotNull(card, "Cash Extension lists no top-up");
        assertEquals(money(10), card.get("amount"), "The newest top-up: " + card);
        assertEquals("Completed", card.get("status"), "The newest top-up: " + card);
        List<String> soft = new ArrayList<>();
        if (!detail.contains("TOP-UPS · 1")) soft.add("no \"TOP-UPS · 1\" on the float");
        if (!money(10).equals(topped)) soft.add("Summary Topped Up \"" + topped + "\"");
        assertSoft(soft);
    }

    @Test
    @Order(3)
    @DisplayName("APC-32 · user1 asks for 5 more and the web accountant skips it: Cash Extension lists £5.00 \"Skipped\"; the float's BALANCE doesn't change")
    void skipped() {
        requireDataChanges("user1 asks for a 5 top-up and the web accountant skips it");
        String ref = requireCollected();
        Phone p = phone("user1");
        Map<String, String> before = floatList(p).floatRow(ref);
        requestTopUp(ref, "5.00", "e2e Android skip " + run(), false);
        Map<String, String> pending = newestCard();
        Object w = webSteps("APC-32 Skip", WebSteps.from(MJS, "settleTopUp", 5.0, "skip", crewName())).get(0);
        assertTrue(ok(w), "The web didn't skip it: " + said(w));
        Map<String, String> card = newestCard();
        Map<String, String> after = floatList(p).floatRow(ref);
        screenshot("petty-cash-topup-skipped");
        System.out.println(">>> asked: " + pending + " · web: " + said(w) + " · now " + card + " · balance " + (before == null ? "?" : before.get("tvBalanceValue"))
                + " → " + (after == null ? "?" : after.get("tvBalanceValue")));
        assertNotNull(card, "Cash Extension lists no top-up");
        assertEquals(money(5), card.get("amount"), "The newest top-up: " + card);
        assertEquals("Skipped", card.get("status"), "The newest top-up: " + card);
        List<String> soft = new ArrayList<>();
        if (pending == null || !"Pending".equals(pending.get("status")) || !money(5).equals(pending.get("amount"))) soft.add("before the skip: " + pending);
        if (before == null || after == null || !before.get("tvBalanceValue").equals(after.get("tvBalanceValue"))) {
            soft.add("BALANCE changed: " + (before == null ? null : before.get("tvBalanceValue")) + " → " + (after == null ? null : after.get("tvBalanceValue")));
        }
        assertSoft(soft);
    }

    @Test
    @Order(4)
    @DisplayName("APC-33 · A partial top-up: user1 asks for 8; the web accountant tops up 3 (\"Partial Top-Up\": Submit waits for the note); Cash Extension lists £8.00 \"Partial\"; the float's Topped Up grows by £3.00")
    void partial() {
        requireDataChanges("user1 asks for an 8 top-up and the web accountant part-tops it up (3, with a note)");
        String ref = requireCollected();
        Phone p = phone("user1");
        PettyCashPage pc = floatList(p);
        pc.floatRow(ref);
        assertTrue(pc.openFloat(ref), "user1 should open #" + ref + ". Screen: " + pc.describeScreen());
        String toppedBefore = pc.valueRightOf("Topped Up");
        requestTopUp(ref, "8.00", "e2e Android partial " + run(), false);
        Map<String, String> pending = newestCard();
        Object w = webSteps("APC-33 partial top-up", WebSteps.from(MJS, "partialTopUp", 8.0, 3.0,
                "e2e Android partial note " + run(), crewName())).get(0);
        Map<String, String> card = newestCard();
        pc = floatList(p);
        pc.floatRow(ref);
        assertTrue(pc.openFloat(ref), "user1 should open #" + ref + ". Screen: " + pc.describeScreen());
        List<String> detail = pc.floatDetailTexts();
        String toppedAfter = pc.valueRightOf("Topped Up");
        screenshot("petty-cash-topup-partial");
        System.out.println(">>> asked " + pending + " · web " + w + " · now " + card + " · Topped Up " + toppedBefore + " → " + toppedAfter);
        assertTrue(ok(w), "The web couldn't part-top it up: " + map(w).get("said"));
        assertNotNull(card, "Cash Extension lists no top-up");
        assertEquals(money(8), card.get("amount"), "The newest top-up: " + card);
        assertEquals("Partial", card.get("status"), "The newest top-up: " + card);
        List<String> soft = new ArrayList<>();
        if (!Boolean.TRUE.equals(map(w).get("offNoNote"))) soft.add("\"Submit Partial Top-Up\" was on without a note");
        if (pending == null || !"Pending".equals(pending.get("status"))) soft.add("before the web step: " + pending);
        if (!detail.contains("Partial")) soft.add("the float's TOP-UPS don't show \"Partial\"");
        double before = amountOf(toppedBefore);
        double after = amountOf(toppedAfter);
        if (Double.isNaN(before) || Double.isNaN(after) || Math.abs(after - before - 3.0) > 0.005) soft.add("Topped Up " + toppedBefore + " → " + toppedAfter + " (+£3.00 expected)");
        assertSoft(soft);
    }

    private static double amountOf(String s) {
        try {
            return Double.parseDouble(s.replaceAll("[^0-9.,-]", "").replace(',', '.'));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }
}
