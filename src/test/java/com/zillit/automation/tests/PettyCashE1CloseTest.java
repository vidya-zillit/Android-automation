package com.zillit.automation.tests;

import com.zillit.automation.core.KitState;
import com.zillit.automation.core.WebSteps;
import com.zillit.automation.pages.PettyCashPage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.zillit.automation.pages.PettyCashPage.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tools → PETTY CASH EXPENSES, closing the float — the iOS kit's e1-close (IPC-40, IPC-41) and the
 * web kit's PCE-40, then the SWEEP. Last class of the chain ({@link PettyCashBaseTest}).
 *
 * <p>Roles: user1 = crew (the closing batch); user2 = approver (approves it). The web accountant
 * audits, posts and — because Android has NO Record Cash Return screen — records user1's cash
 * return, which must be the whole balance (tools/web-steps/cash-expenses.mjs → recordFullReturn).
 *
 * <p>Data (web decisions): Weavers Bakery 13.50 is the run's closing batch ("Close the Float"); once
 * posted the float waits for the cash (Pending Return); the return closes it. Closed floats stay.
 * SWEEP (web, as the web SWEEP): user1's pending kit top-ups are skipped and user1's open floats are
 * listed; settings a failed A1 / D2 case left changed (kit-state "putBack": the cap, coordinator coding,
 * the coordinator row, level 1, payroll reimbursement, user3's Viewing) are put back as recorded. SEED's
 * Viewing, switches and level are kept, as on iOS.
 *
 * <p>Not on Android: Record Cash Return (dead code: RecordCashReturnBottomSheet has no caller),
 * Active Floats for Accounts users, Cash Recon (PCE-41) and Funds (PCE-42) — none of them is reached.
 */
@Order(115)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PettyCashE1CloseTest extends PettyCashBaseTest {

    private static double amountOf(String s) {
        try {
            return Double.parseDouble(s.replaceAll("[^0-9.,-]", "").replace(',', '.'));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    @Test
    @Order(1)
    @DisplayName("APC-40 · user1's last batch (Weavers Bakery 13.50) closes the float (\"Close the Float\": Current float balance, Minus this batch − £13.50, Cash to return); web audit, user2 approves, web posts: the float reads \"Pending Return\" with RETURN")
    void closingBatch() {
        requireDataChanges("user1 submits the closing batch (Weavers Bakery 13.50, Close the Float); the web audits and posts it, user2 approves it (it stays)");
        String floatRef = requireCollected();
        Batch b = submitBatch(WEAVERS, notes("close"), false, true);
        if (!b.said().isEmpty() || b.ref().isEmpty()) fail("The closing batch wasn't submitted (" + (b.said().isEmpty() ? "no history row" : b.said()) + ")");
        String ref = b.ref();
        chainPut("closing", ref);
        chainPut("owed", b.breakdown().getOrDefault("Cash to return", ""));
        String audit = webAudit(ref);
        String dialog = approveBatchAsUser2(ref);
        String posted = webPost(ref, "pc");
        Map<String, String> row = crewFloatRow(floatRef);
        screenshot("petty-cash-pending-return");
        System.out.println(">>> close box " + b.breakdown() + " · web audit: " + audit + " · approve '" + dialog + "' · web post: " + posted
                + " · user1's float " + row);
        assertNotNull(row, "user1's list should show #" + floatRef);
        assertEquals("Pending Return", row.get("tvStatus"), "user1's float row: " + row);
        if ("Pending Return".equals(row.get("tvStatus"))) chainPut("pendingReturn", true);
        List<String> soft = new ArrayList<>();
        if (!("− " + money(13.50)).equals(b.breakdown().get("Minus this batch"))) soft.add("Minus this batch \"" + b.breakdown().get("Minus this batch") + "\"");
        double current = amountOf(b.breakdown().getOrDefault("Current float balance", ""));
        double owed = amountOf(b.breakdown().getOrDefault("Cash to return", ""));
        if (Double.isNaN(current) || Double.isNaN(owed) || (!b.breakdown().containsKey("Minus pending batches") && Math.abs(current - 13.50 - owed) > 0.005)) {
            soft.add("close box doesn't add up: " + b.breakdown());
        }
        if (!"RETURN".equalsIgnoreCase(row.get("tvSpentLabel"))) soft.add("float row label \"" + row.get("tvSpentLabel") + "\" (RETURN expected)");
        assertSoft(soft);
    }

    @Test
    @Order(2)
    @DisplayName("APC-41 · On the web the accountant records user1's cash return (Android has no Record Cash Return): a part amount is refused (\"… full remaining balance …\"); the whole balance closes it; user1's float reads \"Closed\" with LIMIT / CLOSED and CASH RETURNS · 1 \"Full return\"")
    void cashReturn() {
        requireDataChanges("the web accountant records user1's cash return, which closes this run's float (closed floats stay)");
        String floatRef = requireFloat();
        Object w = webSteps("APC-41 cash return", WebSteps.from(MJS, "recordFullReturn", floatRef)).get(0);
        Map<String, Object> r = map(w);
        System.out.println(">>> web cash return: " + r);
        assertTrue(ok(w), "The web didn't close #" + floatRef + " with the cash return: " + r.get("said") + " — " + r.get("line"));
        chainPut("closed", true);
        chainPut("collected", false);
        PettyCashPage pc = floatList(phone("user1"));
        Map<String, String> row = pc.floatRow(floatRef);
        assertNotNull(row, "user1's list should show #" + floatRef);
        assertTrue(pc.openFloat(floatRef), "user1 should open #" + floatRef + ". Screen: " + pc.describeScreen());
        List<String> detail = pc.floatDetailTexts();
        screenshot("petty-cash-float-closed");
        System.out.println(">>> user1's float " + row + " · detail " + detail);
        assertEquals("Closed", row.get("tvStatus"), "user1's float row: " + row);
        List<String> soft = new ArrayList<>();
        if (!String.valueOf(r.get("part")).contains("full remaining balance")) soft.add("a part return wasn't refused: " + r.get("part"));
        if (row.get("tvLimitValue").isEmpty() || row.get("tvClosedValue").isEmpty()) soft.add("no LIMIT / CLOSED values: " + row);
        String owed = str("owed");
        // 24 Nov r10: the phone's "Close the Float" box read "Current float balance £50.00 · Minus this batch − £13.50 · Cash to
        // return £36.50" while £18.25 of the float was already spent on a posted batch (the float itself read "Spent £31.75
        // of £50.00"); the web closed it with the true £18.25. The box starts from the issued amount, not the balance.
        if (!owed.isEmpty() && !owed.equals(row.get("tvClosedValue"))) soft.add("FINDING: the phone's \"Close the Float\" said cash to return "
                + owed + ", the float closed with " + row.get("tvClosedValue") + " (the box starts from the issued amount, not the current balance)");
        if (!detail.contains("CASH RETURNS · 1")) soft.add("no \"CASH RETURNS · 1\" on the float");
        if (!detail.contains("Full return") && detail.contains("CASH RETURNS · 1")) {
            pc.tapText("CASH RETURNS · 1"); // the section opens on a tap, like POSTED BATCHES
            detail = pc.floatDetailTexts();
        }
        if (!detail.contains("Full return")) soft.add("no \"Full return\" on the float (CASH RETURNS opened)");
        assertSoft(soft);
    }

    @Test
    @Order(3)
    @DisplayName("SWEEP · On the web: user1's pending kit top-ups are skipped and user1's open floats are listed; settings a failed case left changed (cap, coding, coordinator, level, payroll, user3's rights) are put back as recorded; SEED's Viewing, switches and level are kept, as on iOS")
    void sweep() {
        requireDataChanges("skips user1's pending kit top-ups on the web");
        List<String> putBack = putBackRecorded();
        Map<String, Object> s = map(webSteps("SWEEP", WebSteps.from(MJS, "sweep", person("user1"))).get(0));
        System.out.println(">>> settings put back: " + (putBack.isEmpty() ? "none left to put back" : putBack));
        System.out.println(">>> sweep: top-ups skipped " + s.get("skipped") + " · user1's open floats " + s.get("open"));
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("at", Instant.now().toString());
        record.put("run", run());
        record.put("skippedTopUps", s.get("skipped"));
        record.put("openFloats", s.get("open"));
        record.put("settingsPutBack", putBack);
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("lastSweep", record);
        KitState.patch(STATE, patch);
        String floatRef = str("float");
        if (!floatRef.isEmpty() && String.valueOf(s.get("open")).contains("#" + floatRef + " ")) {
            System.out.println("!!! this run's float #" + floatRef + " is still open — the next run's SEED settles it on the web");
        }
    }
}
