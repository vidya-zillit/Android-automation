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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.zillit.automation.core.WebSteps.step;
import static com.zillit.automation.pages.PettyCashPage.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tools → PETTY CASH EXPENSES, the rest of the tool's spec (user, 22 Nov: match web and iOS by scenario) —
 * coordinator coding, Out of Pocket via payroll, a top-up asked for while submitting receipts, a receipt
 * approval overridden on the web, and a claim larger than the float. Runs between D1 and E1 of the chain
 * ({@link PettyCashBaseTest}) on its OWN float ("extras", 60), so the run's float and its numbers stay as
 * the iOS / web cases expect; the last case overspends it, which closes it.
 *
 * <p>Roles (phones play crew roles only): user1 = holder; user2 = approver (level 1 of user1's
 * department); user3 = coordinator of user1's department (APC-51 / 52; needs ZILLIT_USER3_UDID and a
 * user of that department — the case FAILS without one, never skips). Every accountant step runs on the
 * web in the same run (audit, post, Ready to Collect / Collected, override, top-ups, Payment Routing).
 *
 * <p>Settings are changed for the run and put back as recorded (kit-state "putBack"; the E1 SWEEP puts
 * back what a failed case left): user3's Petty Cash Viewing, "Require Coordinator Coding", the department's
 * coordinator row, level 1 = user3 for APC-52 (back to user2), "Reimburse out-of-pocket claims via
 * Payroll". What can't be undone stays (floats, batches, posted lines, payment rows); kit batches left
 * pending are rejected by their approver ("e2e Android cleanup NNNN") so the float's balance stays clear.
 *
 * <p>Images (no other kit uses them; typed as each reads): Dees Mobile Nails 49.00, Ninos Trattoria
 * 53.50, Sher-E-Punjab 47.30, Meadowsweet Bakehouse 14.50, Petit Pont Bakery 29.90,
 * Rothwell Antiques 233.00.
 *
 * <p>Not on Android (accountant-only, done on the web here): Audit Queue, Post to Ledger / Sign Off ("Submit for
 * Review" for a non-senior), Payment Routing, Top-Ups and the Approval Queue's Override for accountants — their
 * Android screens open only from a cash push notification (CashExpenseSubNavActivity.kt:512-561), never used;
 * Record Cash Return is dead code (RecordCashReturnBottomSheet has no caller).
 *
 * <p>Android differences found in the code (the cases fail on them, with what the phone shows):
 * <ul>
 *   <li>"Add to Payroll" is always offered — the claim form never reads "Reimburse out-of-pocket claims via
 *       Payroll" (SubmitClaimFormActivity.kt:927-972).</li>
 * </ul>
 */
@Order(114)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PettyCashD2ExtrasTest extends PettyCashBaseTest {

    private static final String NOMINAL = "12-001";
    private static final List<String> TOOL = List.of("Petty Cash Expenses", "Cash Expenses", "Petty Cash");

    @Override
    protected List<Slot> slots() {
        return List.of(
                new Slot("user1", "Holder (crew): floats, receipts and Out of Pocket claims"),
                new Slot("user2", "Approver: petty cash level 1 of user1's department"),
                new Slot("user3", "Coordinator of user1's department (APC-51 / 52; level 1 for APC-52)"));
    }

    @Override
    protected String claimFloatRef() {
        return str("extrasFloat");
    }

    private String requireExtras() {
        requireRunStarted();
        String ref = str("extrasFloat");
        if (ref.isEmpty()) fail("the extras float wasn't requested (APC-50)");
        if (!flag("extrasCollected")) fail("the extras float #" + ref + " isn't collected (APC-50)");
        return ref;
    }

    /** The coordinator's slot: user3 when a third phone is connected, else user2 (moved into user1's department). */
    private String coordSlot() {
        return slotConfigured("user3") ? "user3" : "user2";
    }

    /**
     * With two phones, user2 is the coordinator. The web offers coordinators only from the holder's department, so user2
     * moves into user1's department and designation (recorded in "putBack"; APC-52 / the E1 SWEEP put it back, as the
     * web kits' roles.js does). {@code notApprover}: level 1 of that department goes to another user (any but the two
     * phone users), so user2 codes as a coordinator who isn't an approver (APC-51). Parent session, 24 Nov: nothing
     * parked for want of a third phone.
     */
    private void prepareCoordinator(String dept, boolean notApprover) {
        if (slotConfigured("user3")) return;
        Phone u1 = phone("user1");
        Phone u2 = phone("user2");
        Map<String, Object> to = new LinkedHashMap<>();
        to.put("department", dept);
        to.put("designation", u1.who().designation());
        Map<String, Object> mv = map(webSteps("user2 into " + dept, WebSteps.from("./profile.mjs", "moveProfile", person("user2"), to)).get(0));
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("who", person("user2"));
        rec.put("was", mv.get("before"));
        recordPutBack("user2Profile", rec);
        System.out.println(">>> web: user2 " + mv.get("before") + " → " + mv.get("after") + " · on the phone after a relaunch: " + u2.refreshIdentity(project()));
        if (notApprover) {
            Map<String, Object> other = new LinkedHashMap<>();
            other.put("any", true);
            other.put("exclude", List.of(u1.who().name(), u2.who().name()));
            Map<String, Object> lv = map(webSteps(dept + " level 1 to another user", step("setCashLevels", dept, List.of(other))).get(0));
            Map<String, Object> back = new LinkedHashMap<>();
            back.put("dept", dept);
            back.put("approver", person("user2"));
            recordPutBack("levels", back);
            System.out.println(">>> web: " + dept + " level 1 → " + lv.get("picked") + ": " + lv.get("saved"));
            assertTrue(String.valueOf(lv.get("saved")).matches("(?is).*(saved successfully|builder closed).*"), dept + "'s level 1 wasn't moved off user2: " + lv);
        }
    }

    private String dept() {
        String d = str("dept");
        if (d.isEmpty()) fail("user1's department isn't known (A1 SEED reads it)");
        return d;
    }

    /** Web: audit → user2 approves on the phone → web posts. Returns one line. */
    private String auditApprovePost(String ref, String kind) {
        String audit = webAudit(ref);
        String dialog = approveBatchAsUser2(ref);
        String posted = webPost(ref, kind);
        return "audit: " + audit + " · approve: " + dialog + " · post: " + posted;
    }

    private Map<String, String> historyRow(boolean oop, Receipt r) {
        List<Map<String, String>> rows = historyRows(oop, vendor(r));
        return rows.isEmpty() ? null : rows.get(0);
    }

    // ------------------------------------------------------------------ the extras float

    @Test
    @Order(1)
    @DisplayName("APC-50 · The extras float: user1 requests 60 (Run of Show), user2 approves it, the web makes it Ready to Collect and Collected; user1's row reads \"Collected\"")
    void extrasFloat() {
        requireDataChanges("user1 requests a second float (60) for the extra scenarios; user2 approves it, the web issues it (the last case closes it)");
        requireRunStarted();
        Map<String, String> r = requestFloat("60", "e2e Android float extras " + run());
        if (!r.get("error").isEmpty() || r.get("ref").isEmpty()) {
            fail("the extras float wasn't created (" + (r.get("error").isEmpty() ? "no new row" : r.get("error")) + ")");
        }
        String ref = r.get("ref");
        chainPut("extrasFloat", ref);
        PettyCashPage ap = openInQueue(ref, true);
        assertTrue(ap.isFloatApproval(ref, Duration.ofSeconds(20)), "#" + ref + " should open for user2. Screen: " + ap.describeScreen());
        assertTrue(ap.tapAction("Approve"), "user2 should have Approve on #" + ref + " (actions " + ap.actions() + ")");
        assertTrue(ap.waitLeft("#" + ref + " — Float Request", Duration.ofSeconds(20)), "Approve should close the page. Screen: " + ap.describeScreen());
        List<Object> w = webSteps("APC-50 issue #" + ref, step("readyToCollect", ref), step("markCollected", ref));
        assertTrue(ok(w.get(0)), "The web didn't make #" + ref + " Ready to Collect: " + said(w.get(0)));
        assertTrue(ok(w.get(1)), "The web didn't mark #" + ref + " Collected: " + said(w.get(1)));
        Map<String, String> row = crewFloatRow(ref);
        System.out.println(">>> extras float #" + ref + ": web " + w + " · row " + row);
        assertNotNull(row, "user1's list should show #" + ref);
        assertEquals("Collected", row.get("tvStatus"), "user1's extras float row: " + row);
        chainPut("extrasCollected", true);
    }

    // ------------------------------------------------------------------ coordinator coding

    @Test
    @Order(2)
    @DisplayName("APC-51 · Coordinator coding: the web turns \"Require Coordinator Coding\" on and makes user3 the coordinator of user1's department; user1's receipt (Dees Mobile Nails 49.00) reads \"With Coordinator\"; user3 (not an approver) codes it in \"Coding Queue\" → \"Send to Accountant\"; it waits for the accountant")
    void codingPettyCash() {
        requireDataChanges("turns coordinator coding on and makes user3 the coordinator for the run (put back in APC-52); user1 submits Dees Mobile Nails, rejected by user2 after the web audit as cleanup");
        requireExtras();
        String dept = dept();
        prepareCoordinator(dept, true);
        Phone c3 = phone(coordSlot());
        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("who", person(coordSlot()));
        plan.put("tools", TOOL);
        plan.put("set", Map.of("Viewing", true));
        List<Object> on = webSteps("APC-51 coding on",
                WebSteps.from("./rights.mjs", "seed", List.of(plan)),
                WebSteps.from(MJS, "setCodingRequired", true),
                WebSteps.from(MJS, "setCoordinators", dept, List.of(person(coordSlot())), true));
        recordPutBack("user3Rights", on.get(0));
        recordPutBack("coding", map(on.get(1)).get("before"));
        Map<String, Object> coord = new LinkedHashMap<>();
        coord.put("dept", dept);
        coord.put("before", map(on.get(2)).get("before"));
        recordPutBack("coordinators", coord);
        chainPut("codingOn", true);
        System.out.println(">>> coding on: " + on);
        assertTrue(Boolean.TRUE.equals(map(on.get(1)).get("after")), "\"Require Coordinator Coding\" didn't turn on: " + on.get(1));
        Object missing = map(on.get(2)).get("missing");
        assertTrue(missing == null || String.valueOf(missing).equals("[]"), "user3 couldn't be made " + dept
                + "'s coordinator (the picker lists only that department's users): " + on.get(2));

        Batch b = submitBatch(DEES, notes("coding pc"), false, false);
        if (!b.said().isEmpty() || b.ref().isEmpty()) fail("Dees Mobile Nails wasn't submitted (" + (b.said().isEmpty() ? "no history row" : b.said()) + ")");
        String ref = b.ref();
        chainPut("codingPc", ref);
        String statusBefore = b.row().get("tvStatus");

        PettyCashPage cq = landing(c3);
        List<String> tiles = cq.landingTexts();
        if (!tiles.contains(CODING_QUEUE)) {
            // The coordinator flag comes with the tool's metadata, read when the app starts.
            c3.relaunch();
            c3.enterProject(project(), Duration.ofSeconds(90));
            cq = landing(c3);
            tiles = cq.landingTexts();
        }
        assertTrue(tiles.contains(CODING_QUEUE), c3.slot + " (" + c3.who().name() + ") has no \"Coding Queue\" tile with coding on: " + tiles);
        assertTrue(cq.openCodingQueue(), "user3's Coding Queue should open. Screen: " + cq.describeScreen());
        List<String> refs = cq.codingRefs();
        assertTrue(refs.contains(ref), "user3's Coding Queue doesn't list #" + ref + ": " + refs);
        assertTrue(cq.openCodingBatch(ref), "user3 should open #" + ref + ". Screen: " + cq.describeScreen());
        List<String> actions = cq.actions();
        String code = cq.pickCostCode(NOMINAL);
        assertTrue(cq.tapAction(SEND_TO_ACCOUNTANT), "\"Send to Accountant\" should be offered (actions " + actions + ")");
        boolean sent = cq.waitLeft("#" + ref, Duration.ofSeconds(25));
        Map<String, String> row = historyRow(false, DEES);
        screenshot("petty-cash-coding-pc");
        // Cleanup: a pending batch would hold the extras float's balance — the web audits it and user2 rejects it (with
        // two phones, level 1 goes back to user2 first).
        if (sent && !slotConfigured("user3")) {
            Object lv = webSteps("level 1 back to user2", step("setCashLevels", dept, List.of(person("user2")))).get(0);
            System.out.println(">>> web: level 1 back to user2: " + map(lv).get("saved"));
            if (String.valueOf(map(lv).get("saved")).matches("(?is).*(saved successfully|builder closed).*")) clearPutBack("levels");
        }
        String cleanup = sent ? "audit: " + webAudit(ref) + " · user2 → " + rejectBatchAs("user2", ref, cleanupReason()) : "not sent: left with the coordinator";
        System.out.println(">>> coding #" + ref + ": status before " + statusBefore + " · actions " + actions + " · cost code '" + code
                + "' · sent " + sent + " · row " + row + " · " + cleanup);
        assertEquals("With Coordinator", statusBefore, "user1's row right after submitting (coding on)");
        assertTrue(sent, "\"Send to Accountant\" should close the batch. Screen: " + cq.describeScreen());
        assertNotNull(row, "user1's Receipts History doesn't list \"" + vendor(DEES) + "\"");
        List<String> soft = new ArrayList<>();
        if (!List.of("In Audit", "Coded").contains(row.get("tvStatus"))) soft.add("after coding the row reads \"" + row.get("tvStatus") + "\" (waiting for the accountant: In Audit expected)");
        if (code.isEmpty()) soft.add("couldn't pick cost code " + NOMINAL + " on the coding card");
        if (!cleanup.contains("rejected")) soft.add("cleanup: " + cleanup);
        assertSoft(soft);
    }

    @Test
    @Order(3)
    @DisplayName("APC-52 · A coordinator who is also the level-1 approver: with user3 on level 1, user3 codes user1's Out of Pocket claim (Ninos Trattoria 53.50) → \"Send to Accountant\" (In Audit); the web audits it → \"Awaiting Approval\"; user3 approves it in the Approval Queue like any approver → \"Ready to Post\"; the web posts it; level 1, coding and the coordinator are put back")
    void codingApprover() {
        requireDataChanges("makes user3 level 1 for the run (back to user2); user1 submits an OOP claim that user3 codes and approves, audited and posted on the web (it stays); coding settings put back");
        requireRunStarted();
        if (!flag("codingOn")) fail("coordinator coding isn't on (APC-51)");
        String dept = dept();
        prepareCoordinator(dept, false);
        Phone c3 = phone(coordSlot());
        List<String> soft = new ArrayList<>();
        Map<String, Object> levels = map(webSteps("APC-52 level 1 = the coordinator", step("setCashLevels", dept, List.of(person(coordSlot())))).get(0));
        Map<String, Object> lv = new LinkedHashMap<>();
        lv.put("dept", dept);
        lv.put("approver", person("user2"));
        recordPutBack("levels", lv);
        String ref = "";
        List<String> actions = List.of();
        String statusBefore = "";
        String afterCoding = "";
        String afterAudit = "";
        String afterApproval = "";
        String posted = "";
        try {
            assertTrue(String.valueOf(levels.get("saved")).matches("(?is).*(saved successfully|builder closed).*"), "level 1 = user3 wasn't saved: " + levels);
            Batch b = submitBatch(NINOS, notes("coding oop"), true, false);
            if (!b.said().isEmpty() || b.ref().isEmpty()) fail("Ninos Trattoria wasn't submitted (" + (b.said().isEmpty() ? "no history row" : b.said()) + ")");
            ref = b.ref();
            chainPut("codingOop", ref);
            statusBefore = b.row().get("tvStatus");
            // 1. user3 codes it: the coding screen only forwards it to accounts (Save Draft / Send to Accountant).
            PettyCashPage cq = landing(c3);
            assertTrue(cq.openCodingQueue(), "user3's Coding Queue should open. Screen: " + cq.describeScreen());
            assertTrue(cq.codingRefs().contains(ref), "user3's Coding Queue doesn't list the OOP claim #" + ref + ": " + cq.codingRefs());
            assertTrue(cq.openCodingBatch(ref), "user3 should open #" + ref + ". Screen: " + cq.describeScreen());
            actions = cq.actions();
            cq.pickCostCode(NOMINAL);
            assertTrue(cq.tapAction(SEND_TO_ACCOUNTANT), "\"" + SEND_TO_ACCOUNTANT + "\" should be offered (actions " + actions + ")");
            assertTrue(cq.waitLeft("#" + ref, Duration.ofSeconds(25)), "\"" + SEND_TO_ACCOUNTANT + "\" should close the batch. Screen: " + cq.describeScreen());
            Map<String, String> row = historyRow(true, NINOS);
            afterCoding = row == null ? "not listed" : row.get("tvStatus");
            // 2. The web accountant audits it and sends it on → 3. it waits in the Approval Queue.
            String audit = webAudit(ref);
            row = historyRow(true, NINOS);
            afterAudit = row == null ? "not listed" : row.get("tvStatus");
            // 4. user3 approves it there, like any approver (no automatic approval for the coordinator).
            String dialog = approveBatchAs(coordSlot(), ref);
            // 5. It moves on.
            row = historyRow(true, NINOS);
            afterApproval = row == null ? "not listed" : row.get("tvStatus");
            posted = "Ready to Post".equals(afterApproval) ? webPost(ref, "oop") : "not posted (reads " + afterApproval + ")";
            screenshot("petty-cash-coding-approver");
            System.out.println(">>> #" + ref + ": before " + statusBefore + " · user3 coding actions " + actions + " · after coding " + afterCoding
                    + " · audit " + audit + " · after audit " + afterAudit + " · user3 approve '" + dialog + "' · after approval " + afterApproval
                    + " · web post " + posted);
        } finally {
            List<String> back = putBackRecorded();
            chainPut("codingOn", false);
            System.out.println(">>> put back: " + back);
        }
        assertEquals("With Coordinator", statusBefore, "user1's OOP row right after submitting (coding on)");
        assertEquals("Awaiting Approval", afterAudit, "after the web audit #" + ref + " should wait in the Approval Queue");
        assertEquals("Ready to Post", afterApproval, "after user3 (level 1) approved #" + ref);
        if (!List.of("In Audit", "Coded").contains(afterCoding)) soft.add("after coding #" + ref + " reads \"" + afterCoding + "\" (In Audit expected)");
        if (!actions.contains(SEND_TO_ACCOUNTANT)) soft.add("coding actions " + actions);
        assertSoft(soft);
    }

    // ------------------------------------------------------------------ Out of Pocket via payroll

    @Test
    @Order(4)
    @DisplayName("APC-53 · Out of Pocket via payroll: the web turns \"Reimburse out-of-pocket claims via Payroll\" on; user1's claim (Sher-E-Punjab 47.30) offers \"Add to Payroll\" and goes by payroll; posted, Payment Routing lists it under Payroll Additions; turned off again, the phone doesn't offer it; put back as recorded")
    void oopPayroll() {
        requireDataChanges("turns payroll reimbursement on for the run (put back as recorded); user1's OOP claim by payroll is approved by user2 and posted on the web (it stays)");
        requireRunStarted();
        Map<String, Object> on = map(webSteps("APC-53 payroll on", WebSteps.from(MJS, "setPayrollReimbursement", true)).get(0));
        recordPutBack("payroll", on.get("before"));
        List<String> soft = new ArrayList<>();
        Batch b = null;
        Map<String, Object> routing = Map.of();
        String flow = "";
        boolean offeredWhenOff = false;
        try {
            assertTrue(Boolean.TRUE.equals(on.get("after")), "payroll reimbursement didn't turn on: " + on);
            b = submitBatch(SHER_E_PUNJAB, notes("oop payroll"), true, false, pc -> pc.payrollOffered() ? pc.tapPayroll() : "NOT OFFERED");
            if (!b.said().isEmpty() || b.ref().isEmpty()) fail("Sher-E-Punjab wasn't submitted (" + (b.said().isEmpty() ? "no history row" : b.said()) + ")");
            chainPut("oopPayroll", b.ref());
            flow = auditApprovePost(b.ref(), "oop");
            routing = map(webSteps("APC-53 Payment Routing", WebSteps.from(MJS, "paymentRouting", b.ref())).get(0));
            Map<String, Object> off = map(webSteps("APC-53 payroll off", WebSteps.from(MJS, "setPayrollReimbursement", false)).get(0));
            assertFalse(Boolean.TRUE.equals(off.get("after")), "payroll reimbursement didn't turn off: " + off);
            PettyCashPage pc = section(phone("user1"), true, SUBMIT_RECEIPTS);
            assertTrue(pc.openNewClaim(true), "\"New Expense Claim\" should open the OOP form. Screen: " + pc.describeScreen());
            offeredWhenOff = pc.payrollOffered();
            screenshot("petty-cash-oop-payroll-off");
            pc.leaveClaimFormDiscarding();
        } finally {
            Map<String, Object> back = map(webSteps("APC-53 payroll back", WebSteps.from(MJS, "setPayrollReimbursement",
                    Boolean.TRUE.equals(on.get("before")))).get(0));
            if (String.valueOf(back.get("after")).equals(String.valueOf(on.get("before")))) clearPutBack("payroll");
            System.out.println(">>> payroll put back: " + back);
        }
        System.out.println(">>> OOP payroll: " + b + " · " + flow + " · routing " + routing + " · offered when off " + offeredWhenOff);
        assertFalse(b.extra().equals("NOT OFFERED"), "\"Add to Payroll\" isn't offered with payroll reimbursement on");
        assertEquals("payroll", routing.get("section"), "Payment Routing for #" + b.ref() + ": " + routing.get("line"));
        if (!b.extra().contains(money(47.30))) soft.add("payroll line \"" + b.extra() + "\"");
        if (offeredWhenOff) soft.add("\"Add to Payroll\" is still offered with payroll reimbursement off (SubmitClaimFormActivity.kt:927-972 never reads the setting)");
        assertSoft(soft);
    }

    // ------------------------------------------------------------------ top-up while submitting, override, excess

    @Test
    @Order(5)
    @DisplayName("APC-54 · A top-up asked for while submitting receipts: Meadowsweet Bakehouse 14.50 with \"Reimburse to Float\" (\"£14.50 will be reimbursed back to your float balance after this batch is posted.\"); web audit, user2 approves, web posts: web Top-Ups lists user1's £14.50; the web tops it up")
    void topUpWithClaim() {
        requireDataChanges("user1 submits Meadowsweet Bakehouse with Reimburse to Float; approved, posted and topped up (it stays)");
        String floatRef = requireExtras();
        Batch b = submitBatch(MEADOWSWEET, notes("top-up"), false, false, PettyCashPage::tapReimburseToFloat);
        if (!b.said().isEmpty() || b.ref().isEmpty()) fail("Meadowsweet Bakehouse wasn't submitted (" + (b.said().isEmpty() ? "no history row" : b.said()) + ")");
        chainPut("topUpBatch", b.ref());
        String flow = auditApprovePost(b.ref(), "pc");
        List<Object> w = webSteps("APC-54 Top-Ups", WebSteps.from(MJS, "topUpListed", 14.5, crewName(), floatRef),
                WebSteps.from(MJS, "settleTopUp", 14.5, "mark", crewName(), floatRef));
        Map<String, Object> listed = map(w.get(0));
        screenshot("petty-cash-topup-with-claim");
        System.out.println(">>> " + b + " · " + flow + " · Top-Ups " + listed + " · topped up " + w.get(1));
        assertEquals(REDUCE, b.settlement(), "14.50 on a 60 float should reduce it");
        assertTrue(b.extra().contains(money(14.50)) && b.extra().contains("reimbursed back to your float"),
                "\"Reimburse to Float\" should say the amount comes back after posting: \"" + b.extra() + "\"");
        assertTrue(Boolean.TRUE.equals(listed.get("listed")), "web Top-Ups doesn't list user1's £14.50 after #" + b.ref() + " was posted: " + listed);
        assertSoft(ok(w.get(1)) ? List.of() : List.of("the web couldn't top it up: " + said(w.get(1))));
    }

    @Test
    @Order(6)
    @DisplayName("APC-55 · A receipt approval overridden on the web: Petit Pont Bakery 29.90 audited, then overridden in the web Approval Queue (\"Override\"); user1's row moves on to \"Ready to Post\"; the web posts it")
    void receiptOverridden() {
        requireDataChanges("user1 submits Petit Pont Bakery; the web audits, overrides and posts it (or user2 rejects it as cleanup)");
        requireExtras();
        Batch b = submitBatch(PETIT_PONT, notes("override"), false, false);
        if (!b.said().isEmpty() || b.ref().isEmpty()) fail("Petit Pont Bakery wasn't submitted (" + (b.said().isEmpty() ? "no history row" : b.said()) + ")");
        String ref = b.ref();
        chainPut("overrideBatch", ref);
        String audit = webAudit(ref);
        Object w = webSteps("APC-55 override #" + ref, WebSteps.from(MJS, "overrideBatch", ref)).get(0);
        Map<String, String> row = historyRow(false, PETIT_PONT);
        String after = ok(w) ? "web post: " + webPost(ref, "pc") : "cleanup: user2 → " + rejectBatchAs("user2", ref, cleanupReason());
        screenshot("petty-cash-receipt-overridden");
        System.out.println(">>> audit " + audit + " · override " + w + " · user1's row " + row + " · " + after);
        assertTrue(ok(w), "The web accountant couldn't override #" + ref + ": " + said(w));
        assertNotNull(row, "user1's Receipts History doesn't list \"" + vendor(PETIT_PONT) + "\"");
        assertEquals("Ready to Post", row.get("tvStatus"), "user1's row after the web override: " + row);
    }

    @Test
    @Order(7)
    @DisplayName("APC-56 · A claim larger than the float balance: Rothwell Antiques 233.00 → \"Reimburse Me\" (\"Overdraft £… reimbursed · £… float consumed\"), the excess by \"Bank Transfer (BACS)\" (bank details blank); web audit, user2 approves, web posts: Payment Routing lists it under BACS Payments; the extras float is used up")
    void excessClaim() {
        requireDataChanges("user1 submits Rothwell Antiques, over the extras float; approved and posted (it stays; the float is consumed)");
        String floatRef = requireExtras();
        Batch b = submitBatch(ROTHWELL, notes("excess"), false, false, pc -> pc.payrollOffered() ? "payroll also offered" : "payroll not offered");
        if (!b.said().isEmpty() || b.ref().isEmpty()) fail("Rothwell Antiques wasn't submitted (" + (b.said().isEmpty() ? "no history row" : b.said()) + ")");
        chainPut("excessBatch", b.ref());
        String flow = auditApprovePost(b.ref(), "pc");
        Map<String, Object> routing = map(webSteps("APC-56 Payment Routing", WebSteps.from(MJS, "paymentRouting", b.ref())).get(0));
        Map<String, String> fl = crewFloatRow(floatRef);
        if (fl != null && !List.of("Collected", "Active", "Spending").contains(fl.get("tvStatus"))) chainPut("extrasCollected", false);
        screenshot("petty-cash-excess");
        System.out.println(">>> " + b + " · " + flow + " · routing " + routing + " · extras float " + fl);
        assertEquals(REIMBURSE, b.settlement(), "233.00 is over the extras float's balance: the form should choose Reimburse Me");
        assertEquals(BACS_DESC, b.method(), "the excess goes by Bank Transfer (BACS) by default");
        assertEquals("bacs", routing.get("section"), "Payment Routing for #" + b.ref() + ": " + routing.get("line"));
        List<String> soft = new ArrayList<>();
        if (!b.settlementLine().startsWith("Overdraft ")) soft.add("settlement line \"" + b.settlementLine() + "\"");
        if (fl == null || !List.of("Closed", "Spent").contains(fl.get("tvStatus"))) soft.add("the extras float after the overspend: " + fl);
        System.out.println(">>> what the phone offered for the excess: " + b.method() + " · " + b.extra());
        assertSoft(soft);
    }
}
