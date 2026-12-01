package com.zillit.automation.tests;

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

import static com.zillit.automation.pages.PettyCashPage.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tools → PETTY CASH EXPENSES → Out of Pocket — the iOS kit's c1-oop (IPC-20, IPC-21) and the web
 * kit's PCE-20 / PCE-21 for what Android has. Third class of the chain ({@link PettyCashBaseTest}).
 *
 * <p>Roles: user1 = crew (claims a receipt paid with own money); user2 = approver (approves it).
 * The web accountant audits and posts it (Out of Pocket Post &amp; Ledger).
 *
 * <p>Data (web decisions; user, 21 Nov): Northgate Pharmacy 24.49 is the run's OOP claim, by Bank
 * Transfer (BACS, the default) with the bank details LEFT BLANK (Android doesn't require them, as
 * iOS); it is posted and stays. The currency is whatever the form pre-fills (the project default).
 *
 * <p>Not on Android: Payment Routing (accountant-only; web). The web kit's override by A (PCE-21,
 * another approver at level 1) isn't repeated: as on iOS, the case records whether user2 sees
 * "⚡ Override" next to Approve / Reject.
 */
@Order(112)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PettyCashC1OopTest extends PettyCashBaseTest {

    @Test
    @Order(1)
    @DisplayName("APC-20 · user1 claims an Out of Pocket receipt (Northgate Pharmacy 24.49, \"Bank Transfer (BACS)\" — \"Direct to your bank · 1–3 working days\", bank details blank): the form closes; Out of Pocket Receipts History lists it £24.49")
    void oopClaim() {
        requireDataChanges("user1 submits the run's Out of Pocket claim (Northgate Pharmacy 24.49, BACS, no bank details; it stays)");
        requireRunStarted();
        Batch b = submitBatch(NORTHGATE, notes("oop"), true, false);
        if (!b.ref().isEmpty()) chainPut("oop", b.ref());
        screenshot("petty-cash-oop-claim");
        assertEquals("", b.said(), "Submit OOP Claim for Coding & Approval: " + b.said());
        assertNotNull(b.row(), "Out of Pocket Receipts History doesn't list \"" + vendor(NORTHGATE) + "\"");
        assertFalse(b.ref().isEmpty(), "No batch reference in the row: " + b.row());
        List<String> soft = new ArrayList<>();
        if (!BACS_DESC.equals(b.method())) soft.add("reimbursement \"" + b.method() + "\" (Bank Transfer (BACS) is the default)");
        if (b.currency().isEmpty()) soft.add("no claim currency");
        if (!money(24.49).equals(b.row().get("tvAmount"))) soft.add("row amount " + b.row().get("tvAmount"));
        if (!b.file().contains(NORTHGATE.file())) soft.add("file \"" + b.file() + "\"");
        System.out.println(">>> OOP row settlement / category / date: \"" + b.row().get("tvUserDept") + "\" · status " + b.row().get("tvStatus"));
        assertSoft(soft);
    }

    @Test
    @Order(2)
    @DisplayName("APC-21 · The OOP claim: web audit; user2 sees \"Approve\" / \"Reject\" (\"⚡ Override\" only with the override grant) on the \"Out-of-Pocket\" batch and approves; web posts; user1's Out of Pocket row reads \"Posted\"")
    void oopApprovedPosted() {
        requireDataChanges("the web audits the OOP claim, user2 approves it, the web posts it (it stays)");
        requireRunStarted();
        String ref = str("oop");
        if (ref.isEmpty()) fail("the OOP claim wasn't submitted (APC-20)");
        String audit = webAudit(ref);

        PettyCashPage ap = openInQueue(ref, false);
        assertTrue(ap.isBatchApproval(ref, Duration.ofSeconds(20)), "Batch #" + ref + " should open. Screen: " + ap.describeScreen());
        List<String> header = ap.screenTexts();
        List<String> actions = ap.actions();
        boolean override = actions.stream().anyMatch(a -> a.contains("Override"));
        System.out.println(">>> web audit: " + audit + " · user2 on #" + ref + ": " + header + " · actions " + actions
                + " · Override " + (override ? "SHOWN" : "not shown"));
        assertTrue(actions.contains("Approve") && actions.contains("Reject"), "user2 should have Approve and Reject (actions " + actions + ")");
        String dialog = ap.approveBatch();
        assertFalse(dialog.isEmpty(), "\"Approve\" should ask \"Approve Batch\". Screen: " + ap.describeScreen());
        assertTrue(ap.waitLeft("#" + ref, Duration.ofSeconds(25)), "After Approve the batch should close (toast \"Batch approved\"). Screen: "
                + ap.describeScreen());
        String posted = webPost(ref, "oop");
        List<Map<String, String>> rows = historyRows(true, vendor(NORTHGATE));
        Map<String, String> row = rows.isEmpty() ? null : rows.get(0);
        screenshot("petty-cash-oop-posted");
        System.out.println(">>> web post: " + posted + " · user1's OOP row " + row);
        assertNotNull(row, "user1's Out of Pocket Receipts History doesn't list \"" + vendor(NORTHGATE) + "\"");
        assertEquals("Posted", row.get("tvStatus"), "user1's row: " + row);
        List<String> soft = new ArrayList<>();
        if (!header.contains("Out-of-Pocket")) soft.add("no \"Out-of-Pocket\" pill on the batch");
        if (!("Approve batch #" + ref + "?").equals(dialog)) soft.add("approve dialog \"" + dialog + "\"");
        assertSoft(soft);
    }
}
