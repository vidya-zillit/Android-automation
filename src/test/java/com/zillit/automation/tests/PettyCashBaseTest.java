package com.zillit.automation.tests;

import com.zillit.automation.core.KitState;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.core.WebSteps;
import com.zillit.automation.pages.PettyCashPage;
import org.junit.jupiter.api.BeforeAll;
import org.opentest4j.TestAbortedException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static com.zillit.automation.pages.PettyCashPage.FLOAT_REQUEST;
import static com.zillit.automation.pages.PettyCashPage.OOP;
import static com.zillit.automation.pages.PettyCashPage.PETTY_CASH;
import static com.zillit.automation.pages.PettyCashPage.QUEUE;
import static com.zillit.automation.pages.PettyCashPage.RECEIPTS_HISTORY;
import static com.zillit.automation.pages.PettyCashPage.SUBMIT_RECEIPTS;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Shared base of the Petty Cash Expenses chain — {@link PettyCashA1FloatsTest} →
 * {@link PettyCashB1ReceiptsTest} → {@link PettyCashC1OopTest} → {@link PettyCashD1TopUpsTest} →
 * {@link PettyCashD2ExtrasTest} → {@link PettyCashE1CloseTest} (class @Order 110 … 115), the iOS kit's
 * a1 … e1 files (ios-e2e/cash-expenses) plus D2, the rest of the tool's spec (user, 22 Nov). The
 * classes are ONE chain and run in that (alphabetical) order; what a later class needs (the run's
 * float, whether it was collected, batch references …) is kept in
 * {@code ~/Downloads/zillit-e2e/android-cash-expenses/kit-state.json → chain}, as the iOS kit keeps
 * it in its chainState.
 *
 * <p>Roles (as on iOS, roles.json): user1 = crew (floats, receipts, Out of Pocket claims, top-ups);
 * user2 = approver, petty cash level 1 of user1's department (the A1 SEED sets it on the web, kept).
 * Every accountant step runs on the web (WebSteps → ios-e2e/cash-expenses/web-steps.js, plus
 * tools/web-steps/cash-expenses.mjs for the steps the iOS kit has no web version of).
 *
 * <p>Records are named "e2e Android … NNNN" — NNNN is this kit's own run counter (kit-state
 * {@code runCounter}), taken by the A1 SEED.
 */
abstract class PettyCashBaseTest extends RoleSuiteTest {

    /** The ios-e2e folder whose web-steps.js the web steps come from. */
    static final String KIT = "cash-expenses";
    /** This kit's own run state: ~/Downloads/zillit-e2e/android-cash-expenses/kit-state.json. */
    static final String STATE = "android-cash-expenses";
    /** tools/web-steps/cash-expenses.mjs (web steps the iOS kit doesn't have). */
    static final String MJS = "./cash-expenses.mjs";

    /** One of the user's receipt images (~/Downloads/receipt-images, the web / iOS kits' images), typed as it reads. */
    record Receipt(String file, String shop, double total) {
        /** Its own folder in the device's Pictures, so the in-app gallery shows it as an album of one. */
        String bucket() {
            return "zillit-e2e-" + file.replaceFirst("\\.png$", "");
        }

        String devicePath() {
            return "/sdcard/Pictures/" + bucket() + "/" + file;
        }

        String amount() {
            return String.format(Locale.ROOT, "%.2f", total);
        }
    }

    static final Receipt GREENFIELD = new Receipt("02-greenfield-market.png", "Greenfield Market", 13.00);
    static final Receipt HARROW = new Receipt("01-harrow-lane-coffee-house.png", "Harrow Lane Coffee House", 18.25);
    static final Receipt NORTHGATE = new Receipt("05-northgate-pharmacy.png", "Northgate Pharmacy", 24.49);
    static final Receipt WEAVERS = new Receipt("22-weavers-bakery.png", "Weavers Bakery", 13.50);
    // The tool's full spec (user, 22 Nov): images no other kit uses, so duplicate checks never clash; typed as each reads.
    static final Receipt DEES = new Receipt("35-dees-mobile-nails.png", "Dees Mobile Nails", 49.00);
    static final Receipt NINOS = new Receipt("37-ninos-trattoria.png", "Ninos Trattoria", 53.50);
    static final Receipt SHER_E_PUNJAB = new Receipt("40-sher-e-punjab.png", "Sher-E-Punjab", 47.30);
    static final Receipt MEADOWSWEET = new Receipt("36-meadowsweet-bakehouse.png", "Meadowsweet Bakehouse", 14.50);
    static final Receipt PETIT_PONT = new Receipt("38-petit-pont-bakery.png", "Petit Pont Bakery", 29.90);
    static final Receipt ROTHWELL = new Receipt("34-rothwell-antiques.png", "Rothwell Antiques", 233.00);
    static final List<Receipt> RECEIPTS = List.of(GREENFIELD, HARROW, NORTHGATE, WEAVERS, DEES, NINOS, SHER_E_PUNJAB,
            MEADOWSWEET, PETIT_PONT, ROTHWELL);

    private static final Set<String> PUSHED = new HashSet<>();

    @Override
    protected List<Slot> slots() {
        return List.of(
                new Slot("user1", "Crew: requests floats, submits receipts and Out of Pocket claims, asks for top-ups"),
                new Slot("user2", "Approver: petty cash level 1 of user1's department (the A1 SEED sets it on the web, kept)"));
    }

    /** Later classes of the chain take SEED's word from the chain (A1 sets it itself). */
    protected boolean inheritsSeed() {
        return true;
    }

    @BeforeAll
    void readChainSeed() {
        if (inheritsSeed()) seeded = flag("seeded");
    }

    // ------------------------------------------------------------------ chain state

    @SuppressWarnings("unchecked")
    static Map<String, Object> chain() {
        Object c = KitState.read(STATE).get("chain");
        return c instanceof Map<?, ?> m ? new LinkedHashMap<>((Map<String, Object>) m) : new LinkedHashMap<>();
    }

    static void chainPut(String key, Object value) {
        Map<String, Object> c = chain();
        c.put(key, value);
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("chain", c);
        KitState.patch(STATE, patch);
    }

    static String str(String key) {
        Object v = chain().get(key);
        return v == null ? "" : String.valueOf(v);
    }

    static boolean flag(String key) {
        return Boolean.TRUE.equals(chain().get(key));
    }

    /** SEED: takes this kit's next run number; the chain's records start empty. */
    static String startRun() {
        Object n = KitState.read(STATE).get("runCounter");
        int next = (n instanceof Number num ? num.intValue() : 0) + 1;
        String run = String.format(Locale.ROOT, "%04d", next);
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("run", run);
        c.put("started", Instant.now().toString());
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("runCounter", next);
        patch.put("chain", c);
        KitState.patch(STATE, patch);
        return run;
    }

    static String run() {
        return str("run");
    }

    // ---- settings changed for the run, put back as recorded (kit-state "putBack"; the E1 SWEEP puts back what's left)

    @SuppressWarnings("unchecked")
    static Map<String, Object> putBacks() {
        Object c = KitState.read(STATE).get("putBack");
        return c instanceof Map<?, ?> m ? new LinkedHashMap<>((Map<String, Object>) m) : new LinkedHashMap<>();
    }

    /** Records what a setting was before the kit changed it (kept until put back). An earlier record is kept. */
    static void recordPutBack(String key, Object before) {
        Map<String, Object> pb = putBacks();
        pb.putIfAbsent(key, before);
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("putBack", pb);
        KitState.patch(STATE, patch);
    }

    static void clearPutBack(String key) {
        Map<String, Object> pb = putBacks();
        pb.remove(key);
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("putBack", pb);
        KitState.patch(STATE, patch);
    }

    /** Puts back every setting still recorded in kit-state "putBack" (web). Returns one line per setting. */
    protected List<String> putBackRecorded() {
        List<String> out = new ArrayList<>();
        Map<String, Object> pb = putBacks();
        if (pb.isEmpty()) return out;
        if (pb.containsKey("levels")) {
            String dept = str("dept").isEmpty() ? String.valueOf(map(pb.get("levels")).get("dept")) : str("dept");
            Object approver = map(pb.get("levels")).get("approver");
            Object r = webSteps("put back the levels", WebSteps.step("setCashLevels", dept, List.of(approver))).get(0);
            out.add("levels of " + dept + " → " + map(r).get("saved"));
            clearPutBack("levels");
        }
        if (pb.containsKey("coordinators")) {
            Map<String, Object> c = map(pb.get("coordinators"));
            Object r = webSteps("put back the coordinators", WebSteps.from(MJS, "putCoordinatorsBack", c.get("dept"), c.get("before"))).get(0);
            out.add("coordinators → " + r);
            clearPutBack("coordinators");
        }
        if (pb.containsKey("coding")) {
            Object r = webSteps("put back coordinator coding", WebSteps.from(MJS, "setCodingRequired", Boolean.TRUE.equals(pb.get("coding")))).get(0);
            out.add("Require Coordinator Coding → " + map(r).get("after"));
            clearPutBack("coding");
        }
        if (pb.containsKey("payroll")) {
            Object r = webSteps("put back payroll reimbursement", WebSteps.from(MJS, "setPayrollReimbursement", Boolean.TRUE.equals(pb.get("payroll")))).get(0);
            out.add("Reimburse via Payroll → " + map(r).get("after"));
            clearPutBack("payroll");
        }
        if (pb.containsKey("cap")) {
            Object r = webSteps("put back the request cap", WebSteps.from(MJS, "setFloatCap", pb.get("cap"))).get(0);
            out.add("request cap → " + map(r).get("after"));
            clearPutBack("cap");
        }
        if (pb.containsKey("user2Profile")) {
            // user2's department / designation, when APC-51 moved them into user1's department as the coordinator.
            Map<String, Object> u = map(pb.get("user2Profile"));
            Object r = webSteps("put back user2's department", WebSteps.from("./profile.mjs", "putProfileBack", u.get("who"), u.get("was"))).get(0);
            out.add("user2's department → " + r);
            clearPutBack("user2Profile");
            System.out.println(">>> user2 on the phone after a relaunch: " + phone("user2").refreshIdentity(project()));
        }
        if (pb.containsKey("user3Rights")) {
            Object r = webSteps("put back user3's rights", WebSteps.from("./rights.mjs", "restore", pb.get("user3Rights"))).get(0);
            out.add("user3's rights → " + r);
            clearPutBack("user3Rights");
        }
        return out;
    }

    /** "e2e Android 0007": in every vendor of the run. */
    static String tag() {
        return "e2e Android " + run();
    }

    static String mainPurpose() {
        return "e2e Android float " + run();
    }

    static String secondPurpose() {
        return "e2e Android float 2 " + run();
    }

    static String vendor(Receipt r) {
        return r.shop() + " · " + tag();
    }

    static String notes(String what) {
        return tag() + " " + what;
    }

    protected void requireRunStarted() {
        if (run().isEmpty()) fail("No run started yet: PettyCashA1FloatsTest's SEED starts one (run it with ZILLIT_ALLOW_DATA_CHANGES=true)");
    }

    protected String requireFloat() {
        requireRunStarted();
        String ref = str("float");
        if (ref.isEmpty()) fail("this run's float wasn't requested (APC-03)");
        return ref;
    }

    protected String requireCollected() {
        String ref = requireFloat();
        if (!flag("collected")) fail("this run's float isn't collected (APC-07)");
        return ref;
    }

    // ------------------------------------------------------------------ web

    protected List<Object> webSteps(String label, WebSteps.Step... steps) {
        return web(KIT, label, steps);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : new LinkedHashMap<>();
    }

    static boolean ok(Object o) {
        return Boolean.TRUE.equals(map(o).get("ok"));
    }

    static String said(Object o) {
        Object s = map(o).get("said");
        return s == null ? String.valueOf(o) : String.valueOf(s);
    }

    /** Web: Audit Queue → the batch → code + verify → Send for Approval (iOS kit's auditSend). Fails when it isn't there. */
    protected String webAudit(String ref) {
        String said = String.valueOf(webSteps("audit #" + ref, WebSteps.step("auditSend", ref)).get(0));
        assertFalse(said.contains("not in the Audit Queue"), "web audit of #" + ref + ": " + said);
        return said;
    }

    /** Web: Post & Ledger → the batch → Post to Ledger ('pc' / 'oop'). Fails when it isn't there. */
    protected String webPost(String ref, String kind) {
        String said = String.valueOf(webSteps("post #" + ref, WebSteps.step("post", ref, kind)).get(0));
        assertFalse(said.startsWith("not in "), "web post of #" + ref + ": " + said);
        return said;
    }

    protected String crewName() {
        return phone("user1").who().name();
    }

    // ------------------------------------------------------------------ navigation

    /** Tools → Petty Cash Expenses → the landing (tiles loaded). */
    protected PettyCashPage landing(Phone p) {
        openTool(p, PettyCashPage.TOOL_NAMES);
        PettyCashPage pc = new PettyCashPage(p.driver);
        assertTrue(pc.isLanding(Duration.ofSeconds(30)), p.slot + ": Petty Cash Expenses should open on its landing "
                + "(\"Petty Cash\" / \"Out of Pocket\"). Screen: " + pc.describeScreen());
        return pc;
    }

    /** The landing, retrying once after a relaunch (a Viewing right SEED just gave reaches the Tools list on refresh). */
    protected PettyCashPage landingWithRetry(Phone p) {
        try {
            return landing(p);
        } catch (AssertionError missing) {
            // Only a right SEED just gave can appear after a relaunch; otherwise relaunching only shows Zillit's lock.
            if (!seeded) throw missing;
            System.out.println(">>> " + p.slot + ": no Petty Cash Expenses row yet — relaunching once (" + missing.getMessage() + ")");
            p.relaunch();
            return landing(p);
        }
    }

    protected PettyCashPage category(Phone p, boolean oop) {
        PettyCashPage pc = landing(p);
        assertTrue(pc.openCategory(oop ? OOP : PETTY_CASH), p.slot + ": the \"" + (oop ? OOP : PETTY_CASH)
                + "\" tile should open its sections. Screen: " + pc.describeScreen());
        return pc;
    }

    protected PettyCashPage section(Phone p, boolean oop, String label) {
        PettyCashPage pc = category(p, oop);
        assertTrue(pc.openSection(label), p.slot + ": the \"" + label + "\" section should open. Screen: " + pc.describeScreen());
        return pc;
    }

    /** user's Petty Cash → Float Request, loaded. */
    protected PettyCashPage floatList(Phone p) {
        PettyCashPage pc = section(p, false, FLOAT_REQUEST);
        assertTrue(pc.waitList(Duration.ofSeconds(30)), p.slot + ": Float Request didn't load. Screen: " + pc.describeScreen());
        return pc;
    }

    /** user1's row of float {@code ref} on a freshly opened Float Request (null when not listed). */
    protected Map<String, String> crewFloatRow(String ref) {
        return floatList(phone("user1")).floatRow(ref);
    }

    /** The landing's Approval Queue → a tab. A missing tile is a missing role (requireRole). */
    protected PettyCashPage queue(Phone p, boolean floats) {
        PettyCashPage pc = landing(p);
        requireRole(pc.landingTexts().contains(QUEUE), p.slot + " (" + p.who().name() + ") has no \"Approval Queue\" tile — "
                + "SEED makes user2 petty cash level 1 of user1's department");
        assertTrue(pc.openApprovalQueue(), p.slot + ": the Approval Queue should open. Screen: " + pc.describeScreen());
        if (!floats) pc.queueTab(false);
        else pc.waitNoSpinner(Duration.ofSeconds(20));
        return pc;
    }

    /** user2: Approval Queue → tab → the row of {@code ref} (waits, then pull-to-refresh) → its detail. */
    protected PettyCashPage openInQueue(String ref, boolean floats) {
        return openInQueue("user2", ref, floats);
    }

    /** {@code slot}: Approval Queue → tab → the row of {@code ref} (waits, then pull-to-refresh) → its detail. */
    protected PettyCashPage openInQueue(String slot, String ref, boolean floats) {
        Phone a = phone(slot);
        PettyCashPage ap = queue(a, floats);
        Map<String, String> row = ap.waitQueueRow(ref, Duration.ofSeconds(6));
        if (row == null) row = ap.queueRowAfterRefresh(ref);
        assertNotNull(row, "#" + ref + " isn't in " + a.who().name() + "'s Approval Queue → "
                + (floats ? PettyCashPage.FLOAT_REQUESTS_TAB : PettyCashPage.RECEIPT_BATCHES_TAB) + ". Rows: " + ap.queueRows());
        System.out.println(">>> user2 queue row: " + row);
        assertTrue(ap.openQueueRow(ref), "user2 should open #" + ref + ". Screen: " + ap.describeScreen());
        return ap;
    }

    /** user2 approves batch {@code ref}: its page → "Approve" → "Approve Batch" → Approve. Returns the dialog's message. */
    protected String approveBatchAsUser2(String ref) {
        return approveBatchAs("user2", ref);
    }

    /** {@code slot} approves batch {@code ref}: its page → "Approve" → "Approve Batch" → Approve. Returns the dialog's message. */
    protected String approveBatchAs(String slot, String ref) {
        PettyCashPage ap = openInQueue(slot, ref, false);
        assertTrue(ap.isBatchApproval(ref, Duration.ofSeconds(20)), "Batch #" + ref + " should open. Screen: " + ap.describeScreen());
        List<String> actions = ap.actions();
        System.out.println(">>> " + slot + " on #" + ref + ": actions " + actions);
        assertTrue(actions.contains("Approve"), slot + " has no Approve on #" + ref + " (actions " + actions
                + ") — it must be level 1 of user1's department");
        String msg = ap.approveBatch();
        assertFalse(msg.isEmpty(), "\"Approve\" should ask \"Approve Batch\". Screen: " + ap.describeScreen());
        assertTrue(ap.waitLeft("#" + ref, Duration.ofSeconds(25)), "After Approve the batch page should close (toast \"Batch approved\"). Screen: "
                + ap.describeScreen());
        return msg;
    }

    /**
     * Cleanup by an approver on the device (the kit's rule for kit floats left awaiting approval): Approval Queue →
     * Float Requests → {@code ref} → Reject → {@code reason} → Confirm Rejection. Returns "rejected" or what stopped it.
     */
    protected String rejectFloatAs(String slot, String ref, String reason) {
        String title = "#" + ref + " — Float Request";
        PettyCashPage ap = queue(phone(slot), true);
        if (ap.waitQueueRow(ref, Duration.ofSeconds(6)) == null && ap.queueRowAfterRefresh(ref) == null) {
            return "#" + ref + " isn't in " + slot + "'s Approval Queue";
        }
        if (!ap.openQueueRow(ref) || !ap.isFloatApproval(ref, Duration.ofSeconds(20))) return "didn't open: " + ap.describeScreen();
        List<String> actions = ap.actions();
        if (!actions.contains("Reject")) return "no Reject for " + slot + " (actions " + actions + ")";
        if (!ap.openRejectPanel()) return "no reason panel";
        ap.confirmRejection(reason);
        return ap.waitLeft(title, Duration.ofSeconds(20)) ? "rejected" : "still open after Confirm Rejection: " + ap.describeScreen();
    }

    /** Cleanup / reject by an approver on the device: batch {@code ref} → Reject → reason → Reject. Returns "rejected" or what stopped it. */
    protected String rejectBatchAs(String slot, String ref, String reason) {
        PettyCashPage ap = queue(phone(slot), false);
        if (ap.waitQueueRow(ref, Duration.ofSeconds(6)) == null && ap.queueRowAfterRefresh(ref) == null) {
            return "#" + ref + " isn't in " + slot + "'s Approval Queue";
        }
        if (!ap.openQueueRow(ref) || !ap.isBatchApproval(ref, Duration.ofSeconds(20))) return "didn't open: " + ap.describeScreen();
        List<String> actions = ap.actions();
        if (!actions.contains("Reject")) return "no Reject for " + slot + " (actions " + actions + ")";
        ap.rejectBatch(reason);
        return ap.waitLeft("#" + ref, Duration.ofSeconds(25)) ? "rejected" : "still open after Reject: " + ap.describeScreen();
    }

    /** "e2e Android cleanup NNNN": the reason the kit's cleanup rejections carry. */
    static String cleanupReason() {
        return "e2e Android cleanup " + run();
    }

    // ------------------------------------------------------------------ floats (user1)

    /**
     * user1: Float Request → New Float → amount, Run of Show, collect today, purpose → Submit Float Request;
     * then the new row (searched by its purpose). Keys: error, currency, yesterdayOff, ref, and the row's ids.
     */
    protected Map<String, String> requestFloat(String amount, String purpose) {
        Phone p = phone("user1");
        PettyCashPage pc = floatList(p);
        assertTrue(pc.openNewFloat(), "\"New Float\" should open the Float Request form. Screen: " + pc.describeScreen());
        Map<String, String> out = new LinkedHashMap<>();
        String currency = pc.waitFloatCurrency(Duration.ofSeconds(15));
        if (currency.isEmpty()) {
            System.out.println("!!! FINDING: the float form's currency wasn't pre-filled with the Production Setup default — picking GBP");
            pc.pickCurrency("tvFloatCurrency", "GBP");
            currency = pc.waitFloatCurrency(Duration.ofSeconds(5));
        }
        out.put("currency", currency);
        pc.typeFloatAmount(amount);
        assertTrue(pc.pickHowLong("Run of Show"), "HOW LONG should offer \"Run of Show\". Screen: " + pc.describeScreen());
        out.put("yesterdayOff", String.valueOf(pc.pickCollectToday()));
        pc.typePurpose(purpose);
        pc.tapSubmitFloat();
        String err = pc.waitFloatSent(Duration.ofSeconds(40));
        out.put("error", err);
        if (!err.isEmpty()) {
            pc.cancelFloatForm();
            return out;
        }
        pc.waitList(Duration.ofSeconds(30));
        Map<String, String> row = newRow(pc, purpose, amount);
        if (row == null) {
            pc.pullToRefresh();
            row = newRow(pc, purpose, amount);
        }
        if (row == null) {
            // As iOS: the reference from user2's web queue, then the row by it.
            String ref = String.valueOf(webSteps("float ref of \"" + purpose + "\"", WebSteps.step("floatRefByPurpose", purpose)).get(0));
            if (!ref.isBlank() && !"null".equals(ref)) {
                pc = floatList(p);
                row = pc.floatRow(ref);
            }
        }
        if (row != null) out.putAll(row);
        out.putIfAbsent("ref", "");
        System.out.println(">>> user1 requested " + amount + " \"" + purpose + "\" → " + out);
        return out;
    }

    private static Map<String, String> newRow(PettyCashPage pc, String purpose, String amount) {
        pc.search(purpose);
        String want = PettyCashPage.money(Double.parseDouble(amount));
        Map<String, String> first = null;
        for (Map<String, String> m : pc.floatRows(false)) {
            if (want.equals(m.get("tvAmount"))) return m;
            if (first == null) first = m;
        }
        return first;
    }

    // ------------------------------------------------------------------ receipts (user1)

    /** What one submitted claim showed, and its Receipts History row (null when not listed). */
    record Batch(String chooser, String file, String date, String settlement, String settlementLine, String count,
                 Map<String, String> breakdown, String currency, String method, String extra, String said,
                 Map<String, String> row) {
        String ref() {
            return row == null ? "" : row.getOrDefault("ref", "");
        }
    }

    /**
     * user1 submits one receipt (image from the in-app gallery, today, amount, vendor "… · e2e Android NNNN",
     * notes) — Petty Cash on this run's float, or Out of Pocket ({@code oop}); {@code closeFloat} taps
     * "Close the Float". Then Receipts History (searched by the vendor) gives the row and its reference.
     */
    protected Batch submitBatch(Receipt r, String notes, boolean oop, boolean closeFloat) {
        return submitBatch(r, notes, oop, closeFloat, null);
    }

    /** The float this class's Petty Cash claims are drawn on (the run's float; D2 uses its own). */
    protected String claimFloatRef() {
        return str("float");
    }

    /**
     * {@link #submitBatch(Receipt, String, boolean, boolean)} with one more step on the filled form before notes and
     * Submit ({@code extra}: e.g. "Add to Payroll", "Reimburse to Float"); what it returns is kept in {@link Batch#extra}.
     */
    protected Batch submitBatch(Receipt r, String notes, boolean oop, boolean closeFloat,
                                java.util.function.Function<PettyCashPage, String> extra) {
        Phone p = phone("user1");
        ensureReceiptImages(p);
        PettyCashPage pc = section(p, oop, SUBMIT_RECEIPTS);
        assertTrue(pc.openNewClaim(oop), "\"New Expense Claim\" should open \"" + (oop ? PettyCashPage.NEW_OOP_CLAIM
                : PettyCashPage.NEW_PC_CLAIM) + "\". Screen: " + pc.describeScreen());
        String chooser = oop ? "" : pc.chooseFloatIfAsked(claimFloatRef());
        String currency = "";
        if (oop) {
            currency = pc.waitClaimCurrency(Duration.ofSeconds(15));
            if (currency.isEmpty()) {
                System.out.println("!!! FINDING: the OOP claim's currency wasn't pre-filled with the Production Setup default — picking GBP");
                assertTrue(pc.pickCurrency("tvClaimCurrency", "GBP"), "Currency → \"Select Currency\" should offer GBP. Screen: " + pc.describeScreen());
                currency = pc.waitClaimCurrency(Duration.ofSeconds(5));
            }
        }
        assertTrue(pc.openImageGallery(), "Choose File should offer \"Image Gallery\". Screen: " + pc.describeScreen());
        p.dismissPermissionPrompts();
        assertTrue(pc.pickBucketImage(r.bucket()), "The in-app gallery album \"" + r.bucket() + "\" (pushed to the device's Pictures) "
                + "should give one photo → \"" + r.file() + "  ·  Ready to upload\". Screen: " + pc.describeScreen());
        String file = pc.receiptFileName();
        assertTrue(pc.setPurchaseDateToday(), "DATE OF PURCHASE should take today. Screen: " + pc.describeScreen());
        String date = pc.purchaseDate();
        pc.typeReceiptAmount(r.amount());
        pc.typeVendor(vendor(r));
        String settlement = oop ? "" : pc.settlement();
        String line = oop ? "" : pc.settlementLine();
        String count = pc.receiptCountText();
        // The count follows the receipt card once its amount / vendor settle (24 Nov, APC-11: read "· 0 receipts" right after
        // typing the vendor): read again for up to 5 s.
        for (int i = 0; i < 10 && count.startsWith("· 0"); i++) {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            count = pc.receiptCountText();
        }
        Map<String, String> breakdown = new LinkedHashMap<>();
        if (closeFloat) {
            assertTrue(pc.tapCloseTheFloat(), "\"" + PettyCashPage.CLOSE_THE_FLOAT + "\" should be offered. Screen: " + pc.describeScreen());
            breakdown = pc.closeBreakdown();
        }
        String method = oop || PettyCashPage.REIMBURSE.equals(settlement) ? pc.paymentMethodDesc() : "";
        String extraSaid = extra == null ? "" : extra.apply(pc);
        pc.typeNotes(notes);
        String said = pc.submitClaim(Duration.ofSeconds(150));
        Map<String, String> row = null;
        if (said.isEmpty()) {
            assertTrue(pc.backToSections(oop ? OOP : PETTY_CASH), "Back should return to the section tiles. Screen: " + pc.describeScreen());
            assertTrue(pc.openSection(RECEIPTS_HISTORY), "Receipts History should open. Screen: " + pc.describeScreen());
            pc.waitList(Duration.ofSeconds(30));
            List<Map<String, String>> rows = pc.historyRows(vendor(r));
            if (rows.isEmpty()) {
                pc.pullToRefresh();
                rows = pc.historyRows(vendor(r));
            }
            row = rows.isEmpty() ? null : rows.get(0);
        } else {
            pc.leaveClaimFormDiscarding();
        }
        Batch b = new Batch(chooser, file, date, settlement, line, count, breakdown, currency, method, extraSaid, said, row);
        System.out.println(">>> user1 claim " + r.shop() + " " + r.amount() + (oop ? " (OOP)" : "") + " → " + b);
        return b;
    }

    /** user1's Receipts History (Petty Cash or Out of Pocket) rows holding {@code query}, freshly opened. */
    protected List<Map<String, String>> historyRows(boolean oop, String query) {
        PettyCashPage pc = section(phone("user1"), oop, RECEIPTS_HISTORY);
        pc.waitList(Duration.ofSeconds(30));
        return pc.historyRows(query);
    }

    // ------------------------------------------------------------------ receipt images on the device

    /**
     * Puts the user's four receipt images in user1's device Pictures, each in its own folder (an
     * album of one in the app's gallery), and scans them into the MediaStore. They stay there
     * (user, 21 Nov). Source: src/test/resources/fixtures/receipts/, else ~/Downloads/receipt-images/.
     */
    protected void ensureReceiptImages(Phone p) {
        if (PUSHED.contains(p.udid)) return;
        Path adb = Paths.get(System.getProperty("user.home"), "Library", "Android", "sdk", "platform-tools", "adb");
        if (!Files.isExecutable(adb)) fail("adb isn't at " + adb + " — it puts the receipt images on " + p.slot + "'s device");
        List<String> missing = new ArrayList<>();
        for (Receipt r : RECEIPTS) {
            Path src = receiptSource(r);
            if (src == null) {
                missing.add(r.file());
                continue;
            }
            adb(adb, p, "shell", "mkdir", "-p", "/sdcard/Pictures/" + r.bucket());
            String pushed = adb(adb, p, "push", src.toAbsolutePath().toString(), r.devicePath());
            if (pushed.startsWith("EXIT ")) fail("adb push of " + r.file() + " to " + p.slot + " failed: " + pushed);
            adb(adb, p, "shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", "file://" + r.devicePath());
        }
        if (!missing.isEmpty()) {
            fail("Receipt images missing: " + missing + " — put them in src/test/resources/fixtures/receipts/ or ~/Downloads/receipt-images/");
        }
        PUSHED.add(p.udid);
        try {
            Thread.sleep(3000); // MediaStore indexes the scan
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static Path receiptSource(Receipt r) {
        Path fx = Paths.get("src", "test", "resources", "fixtures", "receipts", r.file());
        if (Files.exists(fx)) return fx;
        Path dl = Paths.get(System.getProperty("user.home"), "Downloads", "receipt-images", r.file());
        return Files.exists(dl) ? dl : null;
    }

    /** Runs adb on the slot's device; returns its output, or "EXIT n: output" when it failed. */
    private static String adb(Path adb, Phone p, String... args) {
        List<String> cmd = new ArrayList<>();
        cmd.add(adb.toString());
        if (p.udid != null && !p.udid.isBlank() && !"default".equals(p.udid)) {
            cmd.add("-s");
            cmd.add(p.udid);
        }
        cmd.addAll(List.of(args));
        try {
            Process proc = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            String out = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (!proc.waitFor(60, TimeUnit.SECONDS)) {
                proc.destroyForcibly();
                return "EXIT timeout: " + out;
            }
            return proc.exitValue() == 0 ? out : "EXIT " + proc.exitValue() + ": " + out;
        } catch (IOException e) {
            return "EXIT io: " + e.getMessage();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "EXIT interrupted";
        }
    }

    /** Collected soft checks → one failure at the end of a case (like the iOS kit's expect.soft). */
    static void assertSoft(List<String> soft) {
        assertTrue(soft.isEmpty(), String.join(" · ", soft));
    }
}
