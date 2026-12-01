package com.zillit.automation.tests;

import com.zillit.automation.core.Phone;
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
 * Tools → PETTY CASH EXPENSES, receipts on this run's collected float — the iOS kit's b1-receipts
 * (IPC-10 … IPC-13) and the web kit's PCE-10 … PCE-14 for what Android has. Second class of the
 * chain ({@link PettyCashBaseTest}; needs {@link PettyCashA1FloatsTest}'s collected float).
 *
 * <p>Roles: user1 = crew (submits); user2 = approver (rejects batch 1, approves batch 2). The web
 * accountant audits (code + verify → Send for Approval) and posts — the iOS kit's auditSend / post.
 *
 * <p>Data (web decisions): the user's receipt images, typed as each reads, on the run's day; vendors
 * carry " · e2e Android NNNN". Batch 1 (Greenfield Market 13.00) is rejected and stays; batch 2
 * (Harrow Lane Coffee House 18.25) is posted and stays. The images are pushed to user1's device
 * Pictures (one folder each) and kept there; they're picked with the in-app "Image Gallery".
 *
 * <p>Not on Android: Audit Queue / Post & Ledger (web steps here). Android differences: the
 * messages are "Each receipt must have a description and amount." then "Each receipt needs at least
 * one attachment." (iOS: one combined message); the date of purchase isn't checked (code finding,
 * not tested — it would submit); Back with input asks "Save this claim?" whose Save SUBMITS (the
 * suite only taps Discard); Receipts History lists one row per receipt ("#REF · vendor") and doesn't
 * refresh live; the batch Reject asks for its reason in a dialog and drops an empty one.
 */
@Order(111)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PettyCashB1ReceiptsTest extends PettyCashBaseTest {

    @Test
    @Order(1)
    @DisplayName("APC-10 · The submit checks: \"Each receipt must have a description and amount.\", then \"Each receipt needs at least one attachment.\"; Back → \"Save this claim?\" → Discard; Receipts History gains nothing")
    void receiptChecks() {
        requireDataChanges("opens the claim form and leaves it with Discard (nothing is sent)");
        String ref = requireCollected();
        Phone p = phone("user1");
        PettyCashPage pc = section(p, false, RECEIPTS_HISTORY);
        pc.waitList(Duration.ofSeconds(30));
        int before = pc.historyRows(tag()).size();
        assertTrue(pc.backToSections(PETTY_CASH) && pc.openSection(SUBMIT_RECEIPTS), "Submit Receipts should open. Screen: " + pc.describeScreen());
        assertTrue(pc.openNewClaim(false), "\"New Expense Claim\" should open the claim form. Screen: " + pc.describeScreen());
        String chooser = pc.chooseFloatIfAsked(ref);
        pc.tapSubmitClaim();
        String empty = pc.claimError();
        pc.typeReceiptAmount("5.00");
        pc.typeVendor("e2e Android check " + run());
        // Vendor + amount, no attachment: the attachment check stops it (nothing is uploaded or sent).
        pc.tapSubmitClaim();
        String noFile = pc.claimError();
        screenshot("petty-cash-receipt-checks");
        String prompt = pc.leaveClaimFormDiscarding();
        boolean left = !pc.onClaimForm();
        System.out.println(">>> claim checks: empty '" + empty + "' · no file '" + noFile + "' · back '" + prompt + "' · chooser '" + chooser + "'");
        System.out.println("!!! FINDING (code): DATE OF PURCHASE * is not validated on Android (SubmitClaimFormActivity submitClaim) — iOS / web require it");
        assertTrue(left, "Discard should leave the claim form. Screen: " + pc.describeScreen());
        int after = historyRows(false, tag()).size();
        assertEquals(before, after, "Receipts History gained a row from the checks");
        assertEquals(ERR_RECEIPT_FIELDS, empty, "An empty receipt");
        assertEquals(ERR_RECEIPT_FILE, noFile, "A receipt without an attachment");
        assertEquals(SAVE_CLAIM_PROMPT, prompt, "Back with input should ask \"" + SAVE_CLAIM_PROMPT + "\"");
    }

    @Test
    @Order(2)
    @DisplayName("APC-11 · user1 submits batch 1 (Greenfield Market 13.00): \"Reduce My Float\" · \"£13.00 will reduce the float\" · \"· 1 receipt\"; the form closes; Receipts History lists \"#… · Greenfield Market · e2e Android …\" £13.00 \"In Audit\"")
    void batchOne() {
        requireDataChanges("user1 submits batch 1 (Greenfield Market 13.00) with its receipt image (it stays; rejected in APC-12)");
        requireCollected();
        Batch b = submitBatch(GREENFIELD, notes("batch 1"), false, false);
        if (!b.ref().isEmpty()) chainPut("batch1", b.ref());
        screenshot("petty-cash-batch1");
        assertEquals("", b.said(), "Submit Claim for Coding & Approval: " + b.said());
        assertNotNull(b.row(), "Receipts History doesn't list \"" + vendor(GREENFIELD) + "\"");
        assertFalse(b.ref().isEmpty(), "No batch reference in the row: " + b.row());
        List<String> soft = new ArrayList<>();
        if (!REDUCE.equals(b.settlement())) soft.add("settlement \"" + b.settlement() + "\"");
        if (!(money(13) + " will reduce the float").equals(b.settlementLine())) soft.add("settlement line \"" + b.settlementLine() + "\"");
        // FINDING (24 Nov): the count only counts a receipt with a vendor AND an amount, but it is refreshed only when the amount
        // changes (SubmitClaimFormActivity: etAmount's watcher calls updateTotals, etDescription's doesn't). In form order
        // (AMOUNT, then VENDOR) one complete receipt reads "· 0 receipts".
        if (!"· 1 receipt".equals(b.count())) soft.add("FINDING: count \"" + b.count() + "\" with one complete receipt (amount, then vendor,"
                + " in form order; the count isn't refreshed when the vendor is typed)");
        if (!b.file().contains(GREENFIELD.file())) soft.add("file \"" + b.file() + "\"");
        if (!money(13).equals(b.row().get("tvAmount"))) soft.add("row amount " + b.row().get("tvAmount"));
        if (!b.row().get("tvUserDept").startsWith("Reduce Float")) soft.add("row settlement \"" + b.row().get("tvUserDept") + "\"");
        if (!"In Audit".equals(b.row().get("tvStatus"))) soft.add("row status \"" + b.row().get("tvStatus") + "\" (coding is off, so In Audit expected)");
        assertSoft(soft);
    }

    @Test
    @Order(3)
    @DisplayName("APC-12 · Web audit → user2 rejects batch 1 (\"Reject Batch\"; an empty reason sends nothing): user1's row reads \"Rejected\" with the reason; Receipt Details \"Rejected\" / \"Resubmit required\"")
    void rejectBatchOne() {
        requireDataChanges("the web accountant audits batch 1 and user2 rejects it (it stays Rejected)");
        requireRunStarted();
        String ref = str("batch1");
        if (ref.isEmpty()) fail("batch 1 wasn't submitted (APC-11)");
        String reason = "e2e Android reject batch " + run();
        String audit = webAudit(ref);

        PettyCashPage ap = openInQueue(ref, false);
        assertTrue(ap.isBatchApproval(ref, Duration.ofSeconds(20)), "Batch #" + ref + " should open. Screen: " + ap.describeScreen());
        List<String> header = ap.screenTexts();
        List<String> actions = ap.actions();
        System.out.println(">>> web audit: " + audit + " · user2 on #" + ref + ": " + header + " · actions " + actions);
        assertTrue(actions.contains("Reject"), "user2 has no Reject on #" + ref + " (actions " + actions + ")");
        String dialog = ap.rejectBatch("");
        boolean refused = ap.toolbarTitle().equalsIgnoreCase("#" + ref) && ap.actions().contains("Reject");
        assertFalse(dialog.isEmpty(), "\"Reject\" should open \"Reject Batch\". Screen: " + ap.describeScreen());
        assertTrue(refused, "An empty reason must send nothing (toast \"Reason is required\"): the batch stays open with Reject. Screen: "
                + ap.describeScreen());
        ap.rejectBatch(reason);
        assertTrue(ap.waitLeft("#" + ref, Duration.ofSeconds(25)), "Reject with a reason should close the batch (toast \"Batch rejected\"). Screen: "
                + ap.describeScreen());
        screenshot("petty-cash-batch1-rejected");

        PettyCashPage pc = section(phone("user1"), false, RECEIPTS_HISTORY);
        pc.waitList(Duration.ofSeconds(30));
        List<Map<String, String>> rows = pc.historyRows(vendor(GREENFIELD));
        Map<String, String> row = rows.isEmpty() ? null : rows.get(0);
        System.out.println(">>> user1's row: " + row);
        assertNotNull(row, "user1's Receipts History doesn't list \"" + vendor(GREENFIELD) + "\"");
        assertEquals("Rejected", row.get("tvStatus"), "user1's row: " + row);
        assertTrue(pc.openHistoryRow(vendor(GREENFIELD)), "Receipt Details should open. Screen: " + pc.describeScreen());
        List<String> detail = pc.screenTextsScrolled(6);
        System.out.println(">>> user1's Receipt Details: " + detail);
        List<String> soft = new ArrayList<>();
        if (!dialog.equals("Reject batch #" + ref + "? The crew member will be notified.")) soft.add("dialog \"" + dialog + "\"");
        if (!header.stream().anyMatch(t -> t.contains(money(13)) && t.contains("1 receipt") && t.contains("Reduce Float"))) {
            soft.add("header without \"… · £13.00 · 1 receipt · Reduce Float\"");
        }
        if (!header.contains("Petty Cash") || !header.contains("Awaiting Approval")) soft.add("pills Petty Cash / Awaiting Approval missing");
        if (!reason.equals(row.get("tvDate"))) soft.add("row reason \"" + row.get("tvDate") + "\"");
        if (!detail.contains("Rejected") || !detail.contains("Resubmit required")) soft.add("Receipt Details without Rejected / Resubmit required");
        if (detail.stream().noneMatch(t -> t.contains(reason))) soft.add("Receipt Details without the reason");
        assertSoft(soft);
    }

    @Test
    @Order(4)
    @DisplayName("APC-13 · Batch 2 (Harrow Lane Coffee House 18.25): web audit, user2 approves (\"Approve Batch\"), web posts: user1's row reads \"Posted\"; the float reads \"Spent £18.25 of £50.00\", POSTED BATCHES · 1")
    void batchTwoPosted() {
        requireDataChanges("user1 submits batch 2 (Harrow Lane 18.25); the web audits it, user2 approves it, the web posts it (it stays)");
        String floatRef = requireCollected();
        Batch b = submitBatch(HARROW, notes("batch 2"), false, false);
        if (!b.said().isEmpty() || b.ref().isEmpty()) fail("batch 2 wasn't submitted (" + (b.said().isEmpty() ? "no history row" : b.said()) + ")");
        String ref = b.ref();
        chainPut("batch2", ref);
        String audit = webAudit(ref);
        String dialog = approveBatchAsUser2(ref);
        String posted = webPost(ref, "pc");
        List<Map<String, String>> rows = historyRows(false, vendor(HARROW));
        Map<String, String> row = rows.isEmpty() ? null : rows.get(0);
        if (row != null && "Posted".equals(row.get("tvStatus"))) chainPut("posted", true);
        PettyCashPage pc = floatList(phone("user1"));
        Map<String, String> fl = pc.floatRow(floatRef);
        assertTrue(pc.openFloat(floatRef), "user1 should open #" + floatRef + ". Screen: " + pc.describeScreen());
        List<String> detail = pc.floatDetailTexts();
        String spent = pc.valueRightOf("Spent");
        screenshot("petty-cash-float-posted");
        System.out.println(">>> web audit: " + audit + " · approve dialog '" + dialog + "' · web post: " + posted + " · user1 row " + row
                + " · float row " + fl + " · detail " + detail + " · Summary Spent " + spent);
        assertNotNull(row, "user1's Receipts History doesn't list \"" + vendor(HARROW) + "\"");
        assertEquals("Posted", row.get("tvStatus"), "user1's row: " + row);
        List<String> soft = new ArrayList<>();
        if (!("Approve batch #" + ref + "?").equals(dialog)) soft.add("approve dialog \"" + dialog + "\"");
        if (fl == null || !("Spent " + money(18.25) + " of " + money(50)).equals(fl.get("tvProgressLabel"))) soft.add("float row: " + fl);
        if (!detail.contains("POSTED BATCHES · 1")) soft.add("no \"POSTED BATCHES · 1\" on the float");
        if (!money(18.25).equals(spent)) soft.add("Summary Spent \"" + spent + "\"");
        assertSoft(soft);
    }
}
