package com.zillit.automation.tests;

import com.zillit.automation.core.DeviceUser;
import com.zillit.automation.core.KitState;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.core.WebSteps;
import com.zillit.automation.pages.InvoicesPage;
import com.zillit.automation.pages.PurchaseOrderPage;
import com.zillit.automation.pages.ToolsPage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.opentest4j.TestAbortedException;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Purchase Order → INVOICES, crew uploader and approver — mirrors the iOS kit (ios-e2e/invoices:
 * SEED, IINV-01 … IINV-05) and the web kit's crew cases (zillit_web/e2e/invoices) where Android has
 * the screen. Case plan: android-map-po-invoices.md, C4.
 *
 * <p>Role slots (as on iOS): user1 — crew uploader (not in Accounts): uploads from Purchase Order →
 * Invoices and follows them in My Invoices; user2 — approver: level 1 of user1's department's
 * invoice levels (SEED sets it). No user3: the iOS kit has none.
 *
 * <p>SEED (web, the iOS kit's {@code ensureViewing} + {@code setInvoiceLevels}): user1 gets Purchase
 * Order Viewing when missing (Invoices sit in that tool; Android closes them without it) and user1's
 * department — read from user1's Create PO form — gets one invoice level, user2. Both are KEPT, as
 * the iOS kit decides; the before-state is recorded in
 * {@code ~/Downloads/zillit-e2e/android-invoices/kit-state.json → lastSeed}.
 *
 * <p>Accountant steps on the web (user, 21 Nov): Inbox → Accept (department = user1's, Effective
 * Date today, no PO) → Pre-approval → Confirm &amp; Send for Approval — the iOS kit's
 * {@code acceptAndSend} — before user2 approves / rejects on Android.
 *
 * <p>Files (user, 21 Nov): each run writes two unique invoice PDFs (number
 * "E2EA-&lt;run&gt;-&lt;MMddHHmm&gt;-&lt;n&gt;", supplier "e2e Android Supplier Ltd", net £100 / £200 +
 * 20% VAT) under build/invoices and pushes them to the device's Documents folder, where they stay —
 * so the server's duplicate check never trips. Accept creates the supplier as a vendor once (the
 * name is fixed, later runs reuse it; vendors Accept makes are kept, as on iOS). Invoice 1 is
 * approved and invoice 2 rejected: both kept (iOS). SWEEP deletes this run's uploads still in Inbox
 * (the creator can). Writes need ZILLIT_ALLOW_DATA_CHANGES=true; web steps need ZILLIT_WEB_PROFILE.
 *
 * <p>22 Nov (user: "Mobile only uploads the invoice, approves/rejects invoice and payment runs"; every accountant
 * step runs on the web in the same run, through the iOS kit's steps and tools/web-steps/invoices.mjs):
 * <ul>
 *   <li>AIN-08: user1 uploads one invoice as Wire Request and one as Cheque Request; the web reads their Payment
 *       Method and accepts + sends them for approval (they stay pending: no decision deletes them).</li>
 *   <li>AIN-09 / AIN-10: the web sets Run Authorization to one level, Level 1 = user2 (the levels before are
 *       recorded in kit-state "runLevels" and put back EXACTLY by SWEEP), posts a kit invoice (Accept, Override,
 *       12-001 at the gross, a bank, Post to Ledger) and creates a BACs run for it ALONE (only when Open Items
 *       reads "1 Selected"); user2 approves one run (it stays approved: can't be undone) and rejects another,
 *       which the web then cancels (its invoice goes back to Open Items, posted).</li>
 *   <li>AIN-11: user2 uploads one invoice; when user2 is in another department the web accepts it into user1's,
 *       so user1's My Department lists an invoice of their department raised by someone else.</li>
 * </ul>
 *
 * <p>Not on Android: the Account Hub accountant console (Invoice Inbox, Register, Pre-approval,
 * Accept, Hold / Release, Override, the accountants' Approval Queue, Invoice Entry, Post to Ledger,
 * Posted Invoices, Return to Approval — web INV-01, 03, 06–08, 10, 14, 20–25); manual entry;
 * multi-file upload; the "Invoice Uploaded" sheet's extracted fields (hidden in the app since 2026-07-23, so
 * AIN-13 compares the reading in My Invoices and the web Inbox review instead).
 *
 * <p>Matched with the web and iOS kits by scenario (user, 22 Nov): AIN-12 is web INV-02's wrong file type (the
 * Document picker's MIME list includes text/plain and the app has no type check — an upload there is the finding);
 * AIN-13 is web INV-05's reading; AIN-14 is iOS IINV-21: "Payment Runs" is for run signers — note the app also
 * shows it to ANY {@code isAccountant} user (project admin + Production accountant / Financial controller,
 * InvoiceListViewModel), so user1 must be crew, and AIN-14 fails saying so when user1 is an accountant.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class InvoicesTest extends RoleSuiteTest {

    private static final String WEB_KIT = "invoices";
    private static final String STATE = "android-invoices";
    private static final String SUPPLIER = "e2e Android Supplier Ltd";

    private Integer run;
    private String dept;
    private String stamp;
    private final List<String> keys = new ArrayList<>();
    private final List<Map<String, Object>> files = new ArrayList<>();
    private final List<Map<String, Object>> uploads = new ArrayList<>();
    private final List<Map<String, Object>> runsMade = new ArrayList<>();
    private List<String> lastSheet = List.of();
    /** Each generated PDF's own facts (number, supplier, ISO dates, net, tax, gross), by invoice number. */
    private final Map<String, Map<String, Object>> facts = new LinkedHashMap<>();
    /** What each upload's "Invoice Uploaded" sheet showed of the reading (empty: the app hides it). */
    private final Map<String, Map<String, String>> previews = new LinkedHashMap<>();
    private boolean runLevelSet;
    private boolean uploaded;
    private final List<String> soft = new ArrayList<>();
    private final Set<Phone> opened = ConcurrentHashMap.newKeySet();
    private ScheduledExecutorService keepAlive;

    @Override
    protected List<Slot> slots() {
        return List.of(
                new Slot("user1", "Crew uploader: uploads invoices from Purchase Order → Invoices (not Accounts)"),
                new Slot("user2", "Approver: level 1 of user1's department's invoice levels (SEED sets it on the web)"));
    }

    // ------------------------------------------------------------ plumbing

    /** Keeps every opened device's Appium session alive (120 s newCommandTimeout) while another device or a web step works. */
    @BeforeAll
    void startKeepAlive() {
        keepAlive = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "invoices-keepalive");
            t.setDaemon(true);
            return t;
        });
        keepAlive.scheduleWithFixedDelay(() -> opened.forEach(p -> {
            try {
                p.driver.getCurrentPackage();
            } catch (RuntimeException ignored) {
            }
        }), 40, 40, TimeUnit.SECONDS);
    }

    @AfterAll
    void stopKeepAlive() {
        if (keepAlive != null) keepAlive.shutdownNow();
    }

    @BeforeEach
    void clearSoft() {
        soft.clear();
    }

    private Phone dev(String slot) {
        Phone p = phone(slot);
        opened.add(p);
        return p;
    }

    private void soft(boolean ok, String what) {
        if (!ok) {
            soft.add(what);
            System.out.println("!!! " + what);
        }
    }

    private void assertSoft() {
        List<String> s = new ArrayList<>(soft);
        soft.clear();
        assertTrue(s.isEmpty(), "Soft checks failed: " + String.join(" | ", s));
    }

    private int run() {
        if (run == null) {
            Object n = KitState.read(STATE).get("runCounter");
            int next = (n instanceof Number x ? x.intValue() : 0) + 1;
            KitState.patch(STATE, Map.of("runCounter", next));
            run = next;
            System.out.println(">>> " + getClass().getSimpleName() + " run " + run);
        }
        return run;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    private void record(String key, Object value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(key, value);
        KitState.patch(STATE, m);
    }

    /**
     * Runs web steps on a background thread while the main thread calls {@code tick} every ~5 s
     * (e.g. watching user2's open queue for a live update). Web failures surface as here.
     */
    private List<Object> webWhile(String label, Runnable tick, WebSteps.Step... steps) {
        CompletableFuture<List<Object>> f = CompletableFuture.supplyAsync(() -> web(WEB_KIT, label, steps));
        while (true) {
            try {
                return f.get(5, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                try {
                    tick.run();
                } catch (RuntimeException ignored) {
                }
            } catch (ExecutionException e) {
                Throwable c = e.getCause();
                if (c instanceof Error err) throw err;
                if (c instanceof RuntimeException re) throw re;
                throw new IllegalStateException(c);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted while the web step ran", e);
            }
        }
    }

    private boolean toolListed(Phone p, String... names) {
        p.goHome(project());
        ToolsPage tools = new ToolsPage(p.driver);
        if (!tools.openToolsTab() || !tools.isLoaded(Duration.ofSeconds(15))) return false;
        PurchaseOrderPage po = new PurchaseOrderPage(p.driver);
        boolean found = false;
        for (String n : names) {
            tools.searchTools(n);
            if (po.toolRowShown(n, Duration.ofSeconds(4))) {
                found = true;
                break;
            }
        }
        tools.clearSearch();
        return found;
    }

    private PurchaseOrderPage landing(Phone p) {
        try {
            openTool(p, PurchaseOrderPage.TOOL_NAMES);
        } catch (AssertionError e) {
            if (seeded) fail(e.getMessage() + " — SEED gave user1 Purchase Order Viewing on the web");
            throw e;
        }
        PurchaseOrderPage po = new PurchaseOrderPage(p.driver);
        assertTrue(po.isLanding(Duration.ofSeconds(25)), p.slot + ": Purchase Order should open \"PURCHASE ORDERS\". Screen: " + po.describeScreen());
        return po;
    }

    /** Purchase Order → "Invoices" tile → INVOICES on {@code tab}. */
    private InvoicesPage invoices(Phone p, String tab) {
        PurchaseOrderPage po = landing(p);
        assertTrue(po.openInvoicesTile(), "The \"Invoices\" tile should be on the landing");
        InvoicesPage inv = new InvoicesPage(p.driver);
        assertTrue(inv.isList(Duration.ofSeconds(25)), p.slot + ": \"Invoices\" should open \"INVOICES\". Screen: " + inv.describeScreen());
        inv.waitSettled(Duration.ofSeconds(45));
        assertTrue(inv.openTab(tab), p.slot + ": the \"" + tab + "\" tab should open");
        return inv;
    }

    /** This run's stamp (once): invoice numbers are "E2EA-<run>-<MMddHHmm>-<tag>". */
    private String stamp() {
        if (stamp == null) stamp = DateTimeFormatter.ofPattern("MMddHHmm").format(ZonedDateTime.now(ZoneOffset.UTC));
        return stamp;
    }

    /**
     * Writes one unique invoice PDF for this run (number = file name = "E2EA-<run>-<stamp>-<tag>", supplier
     * "e2e Android Supplier Ltd", net + 20% VAT) and pushes it to the slot's device Documents folder (kept there).
     */
    private String makeFile(Phone p, String tag, double net) {
        DateTimeFormatter d = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.US); // "22 Nov 2026" (UK would print "Sept")
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate due = today.plusDays(30);
        String key = "E2EA-" + run() + "-" + stamp() + "-" + tag;
        Path pdf = Paths.get("build", "invoices", key + ".pdf");
        try {
            InvoicesPage.writePdf(pdf, InvoicesPage.invoicePages(key, SUPPLIER, d.format(today), d.format(due),
                    "e2e Android invoice line " + tag, net, "e2e Android invoice " + tag + " run " + run()));
        } catch (IOException e) {
            fail("Couldn't write " + pdf + ": " + e.getMessage());
        }
        Map<String, Object> fact = new LinkedHashMap<>();
        fact.put("number", key);
        fact.put("supplier", SUPPLIER);
        fact.put("invoiceDate", today.toString());
        fact.put("dueDate", due.toString());
        fact.put("net", net);
        fact.put("tax", Math.round(net * 20.0) / 100.0);
        fact.put("gross", gross(net));
        facts.put(key, fact);
        String err = InvoicesPage.pushToDevice(p.udid, pdf);
        assertTrue(err.isEmpty(), "adb couldn't push " + pdf.getFileName() + " to " + p.slot + " (" + p.udid + ") " + InvoicesPage.DEVICE_DIR + ": " + err);
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("run", run());
        f.put("slot", p.slot);
        f.put("key", key);
        f.put("net", net);
        f.put("gross", gross(net));
        f.put("at", Instant.now().toString());
        files.add(f);
        record("files", files);
        return key;
    }

    private static double money(Object s) {
        String t = String.valueOf(s == null ? "" : s).replaceAll("[^\\d.-]", "");
        try {
            return t.isEmpty() ? 0 : Double.parseDouble(t);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static double gross(double net) {
        return Math.round(net * 120.0) / 100.0;
    }

    /** This run's two invoice files for AIN-03 (written and pushed to user1's device once). */
    private List<String> files() {
        if (!keys.isEmpty()) return keys;
        Phone p1 = dev("user1");
        for (int i = 1; i <= 2; i++) keys.add(makeFile(p1, String.valueOf(i), 100.0 * i));
        return keys;
    }

    /**
     * The slot uploads {@code key}.pdf from My Invoices with the processing option {@code radioId}
     * (Against PO / Cheque / Wire) and is back on INVOICES. Records the upload for SWEEP. Returns the
     * "Invoice Uploaded" file name.
     */
    private String uploadAs(Phone p, String key, String radioId) {
        InvoicesPage inv = invoices(p, "My Invoices");
        assertTrue(inv.startDocumentPick(), "Upload Invoice → \"Document\". Screen: " + inv.describeScreen());
        p.dismissPermissionPrompts();
        assertTrue(inv.pickSystemFile(key + ".pdf", Duration.ofSeconds(45)), "The system file picker should offer " + key + ".pdf (pushed to "
                + InvoicesPage.DEVICE_DIR + "): " + inv.pickerSeen());
        String out = inv.uploadOutcome(Duration.ofSeconds(180));
        if (out.startsWith("failed")) inv.tapDialogButton("Cancel"); // never "Continue" (an empty invoice)
        assertEquals("preview", out, key + ": the upload should end on \"Invoice Uploaded\"");
        String shownName = inv.previewFileName();
        previews.put(key, inv.previewFields());
        assertTrue(inv.tapSendToAccounts(), "\"Send to Accounts\" should open the invoice type sheet");
        lastSheet = inv.typeSheetTexts();
        assertTrue(inv.checked(InvoicesPage.AGAINST_PO), "\"Against Purchase Order\" is the default type");
        String sent = inv.confirmSend(radioId);
        assertEquals("", sent, key + ": Confirm & Send (" + radioId + ")");
        uploads.add(Map.of("slot", p.slot, "key", key, "type", radioId));
        record("uploads", Map.of("run", run(), "items", uploads, "at", Instant.now().toString()));
        return shownName;
    }

    private void needUploads() {
        requireDataChanges("needs the invoices AIN-03 uploads");
        assertTrue(uploaded, "The invoices weren't uploaded (AIN-03)");
    }

    /** The slot user's department, as their Create PO form pre-fills it ("" when unset). */
    private String departmentOf(Phone p) {
        PurchaseOrderPage po = landing(p);
        assertTrue(po.openAllPurchaseOrders() && po.openTab("My POs") && po.tapFab(), p.slot + " should reach \"Create PO\"");
        assertTrue(po.isForm(PurchaseOrderPage.TITLE_CREATE, Duration.ofSeconds(45)), "\"CREATE PO\" should open. Screen: " + po.describeScreen());
        String d = po.departmentValue();
        po.backFromForm(true);
        return d;
    }

    /**
     * Web: Run Authorization → one level, Level 1 = user2 (once per run). What it was is recorded in kit-state
     * ("runLevels") unless an earlier run's record is still waiting to be put back; SWEEP puts it back exactly.
     */
    private void ensureRunLevel() {
        if (runLevelSet) return;
        Map<String, Object> r = map(web(WEB_KIT, "Run Authorization: Level 1 = user2",
                WebSteps.from("./invoices.mjs", "setRunLevel1", person("user2"))).get(0));
        if (KitState.read(STATE).get("runLevels") == null) record("runLevels", r.get("before"));
        System.out.println(">>> Run Authorization " + r.get("before") + " → " + r.get("after") + " (" + r.get("said") + ") · recorded "
                + KitState.read(STATE).get("runLevels"));
        runLevelSet = true;
    }

    /** Web: the invoice accepted (BACs), overridden and posted, then a BACs run created for it ALONE ("1 Selected"). Returns "PR-…". */
    private String makeRun(String key, double gross) {
        List<Object> res = web(WEB_KIT, "post " + key + " and create a BACs run for it alone",
                WebSteps.from("./invoices.mjs", "postKitInvoice", key, dept, gross),
                WebSteps.from("./invoices.mjs", "createRunFor", key));
        Map<String, Object> posted = map(res.get(0));
        Map<String, Object> made = map(res.get(1));
        String no = String.valueOf(made.get("run"));
        System.out.println(">>> " + key + ": " + posted.get("said") + " · run " + no + " (" + made.get("toast") + ") · Active Runs '" + made.get("row") + "'");
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("run", run());
        rec.put("number", no);
        rec.put("invoice", key);
        rec.put("at", Instant.now().toString());
        runsMade.add(rec);
        record("runs", runsMade);
        assertTrue(Boolean.TRUE.equals(made.get("holds")), "The new run " + no + " should hold " + key + ": " + made);
        return no;
    }

    /** user2: Approval Queue → "Payment Runs" → "PAYMENT RUNS" ("Runs awaiting your approval"). */
    private InvoicesPage runsScreen(Phone p) {
        InvoicesPage inv = invoices(p, "Approval Queue");
        assertTrue(inv.paymentRunsButtonShown(Duration.ofSeconds(10)), p.who().name() + " has no \"Payment Runs\" on the Approval Queue tab although "
                + "the web made them Run Authorization Level 1. Screen: " + inv.describeScreen());
        assertTrue(inv.openPaymentRuns(), "\"Payment Runs\" should open \"PAYMENT RUNS\". Screen: " + inv.describeScreen());
        soft(inv.hasTextMatching("(?i)runs awaiting your approval", Duration.ofSeconds(3)), "Subtitle \"Runs awaiting your approval\". Screen: " + inv.describeScreen());
        return inv;
    }

    private InvoicesPage.RunCard cardFor(InvoicesPage inv, String run) {
        InvoicesPage.RunCard c = inv.runCard(run, Duration.ofSeconds(15));
        if (c == null) {
            inv.refreshRuns();
            c = inv.runCard(run, Duration.ofSeconds(10));
        }
        return c;
    }

    // ------------------------------------------------------------ SEED

    @Test
    @Order(0)
    @DisplayName("SEED · On the web: user1 gets Purchase Order Viewing (Invoices are in that tool); user1's department (from their Create PO form) gets invoice level 1 = user2 (kept, as iOS)")
    void seed() {
        requireDataChanges("gives user1 Purchase Order Viewing and sets user1's department's invoice approval level on the web");
        Phone p1 = dev("user1");
        Phone p2 = dev("user2");
        Map<String, Object> crew = person("user1");
        Map<String, Object> approver = person("user2");
        System.out.println(">>> user1 = " + p1.who() + " · user2 = " + p2.who());

        Object viewing = null;
        boolean listed = toolListed(p1, PurchaseOrderPage.TOOL_NAMES);
        if (!listed) {
            viewing = web(WEB_KIT, "user1's Purchase Order Viewing", WebSteps.step("ensureViewing", crew)).get(0);
            p1.relaunch();
            p1.goHome(project());
            assertTrue(toolListed(p1, PurchaseOrderPage.TOOL_NAMES), "user1 still has no Purchase Order row after the web gave Viewing: " + viewing);
        }
        dept = departmentOf(p1);
        assertFalse(dept.isEmpty(), "Couldn't read " + p1.who().name() + "'s department from the Create PO form");

        List<WebSteps.Step> steps = new ArrayList<>();
        if (listed) steps.add(WebSteps.step("ensureViewing", crew));
        steps.add(WebSteps.from("./dept-levels.mjs", "setLevelsAs", "invoices", dept, List.of(approver)));
        List<Object> res = web(WEB_KIT, "Viewing + " + dept + " invoice level 1 = " + approver.get("name"), steps.toArray(new WebSteps.Step[0]));
        if (listed) viewing = res.get(0);
        Map<String, Object> levels = map(res.get(res.size() - 1));

        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("at", Instant.now().toString());
        rec.put("user1", crew);
        rec.put("user2", approver);
        rec.put("department", dept);
        rec.put("viewing", viewing);
        rec.put("levels", levels);
        rec.put("putBack", "no — kept, as the iOS kit decides (Viewing and the invoice level stay)");
        record("lastSeed", rec);
        System.out.println(">>> " + dept + " invoice levels " + levels.get("before") + " → " + levels.get("saved") + " · Viewing " + viewing);

        assertTrue(Boolean.TRUE.equals(map(map(viewing).get("after")).get("Viewing")), "user1 has no Viewing on Purchase Order: " + viewing);
        assertTrue(Pattern.compile("(?i)saved successfully|builder closed").matcher(String.valueOf(levels.get("saved"))).find(),
                "The invoice levels weren't saved: " + levels.get("saved"));
        seeded = true;
    }

    // ------------------------------------------------------------ read-only

    @Test
    @Order(1)
    @DisplayName("AIN-00 · The connected users: user1 (crew uploader) and user2 (approver) are different people; user1 isn't in Accounts")
    void users() {
        DeviceUser u1 = dev("user1").who();
        DeviceUser u2 = dev("user2").who();
        System.out.println(">>> user1 = " + u1 + " · user2 = " + u2);
        String d = u1.designation().toLowerCase();
        requireRole(!d.contains("accountant") && !d.contains("financial controller"), "user1 (" + u1.name() + ", " + u1.designation()
                + ") looks like an accountant — user1 must be crew (not in Accounts)");
    }

    @Test
    @Order(2)
    @DisplayName("AIN-01 · Entry (user1): Purchase Order → \"Invoices\" → \"INVOICES\": Approval Queue / My Department / My Invoices, \"Search invoices...\", \"Filter Invoices\" (All / Pending / Approved / Rejected), \"Upload Invoice\"; the Tools Invoices row (when listed) opens the same screen")
    void entry() {
        Phone p = dev("user1");
        InvoicesPage inv = invoices(p, "Approval Queue");
        for (String t : InvoicesPage.TABS) {
            assertTrue(inv.tabLabel(t).startsWith(t), "Tab \"" + t + "\" expected, got '" + inv.tabLabel(t) + "'");
        }
        String hint = inv.searchHint();
        assertTrue(hint.matches("Search invoices(\\.\\.\\.|…)"), "Search hint \"Search invoices...\": '" + hint + "'");
        assertTrue("Upload Invoice".equalsIgnoreCase(inv.fabText()), "FAB \"Upload Invoice\": '" + inv.fabText() + "'");
        List<String> options = inv.openFilter();
        assertEquals(List.of("All", "Pending", "Approved", "Rejected"), options, "\"Filter Invoices\" options");
        inv.pickFilter("optionAll");
        assertTrue(inv.openTab("My Invoices"), "My Invoices should open");
        System.out.println(">>> tabs: " + inv.tabLabel("Approval Queue") + " | " + inv.tabLabel("My Department") + " | "
                + inv.tabLabel("My Invoices") + " · My Invoices rows " + inv.rows().size() + " empty='" + inv.emptyMessage() + "'");
        if (inv.rows().isEmpty()) assertEquals("No invoices found", inv.emptyMessage(), "An empty list says so");
        screenshot("invoices-entry");

        // The standalone Tools row (hidden for admin senior accountants; not every project has it).
        p.goHome(project());
        ToolsPage tools = new ToolsPage(p.driver);
        boolean opened = false;
        if (tools.openToolsTab() && tools.isLoaded(Duration.ofSeconds(15))) {
            for (String n : InvoicesPage.TOOL_NAMES) {
                tools.searchTools(n);
                if (tools.openModule(n)) {
                    opened = true;
                    break;
                }
            }
        }
        if (opened) {
            p.dismissPermissionPrompts();
            assertTrue(inv.isList(Duration.ofSeconds(20)), "The Tools Invoices row should open the same \"INVOICES\" screen. Screen: " + inv.describeScreen());
        } else {
            System.out.println(">>> the project's Tools list has no Invoices row for " + p.who().name() + " — Purchase Order → Invoices only");
        }
    }

    // ------------------------------------------------------------ uploads

    @Test
    @Order(3)
    @DisplayName("AIN-02 · A 6-page PDF is refused before any upload (user1): \"File rejected\" / \"PDF has 6 pages. Maximum allowed is 5 pages.\" → OK")
    void tooManyPages() {
        requireDataChanges("pushes a generated 6-page PDF to user1's device and picks it (refused on the device; if not, it goes to S3 / OCR and the preview is closed unsent)");
        Phone p = dev("user1");
        String name = "E2EA-" + run() + "-6pages";
        Path pdf = Paths.get("build", "invoices", name + ".pdf");
        List<List<String>> pages = new ArrayList<>();
        for (int i = 1; i <= 6; i++) pages.add(List.of("e2e Android", "Page " + i + " of 6 — not an invoice (page-limit check)"));
        try {
            InvoicesPage.writePdf(pdf, pages);
        } catch (IOException e) {
            fail("Couldn't write " + pdf + ": " + e.getMessage());
        }
        String err = InvoicesPage.pushToDevice(p.udid, pdf);
        assertTrue(err.isEmpty(), "adb couldn't push " + pdf.getFileName() + ": " + err);

        InvoicesPage inv = invoices(p, "My Invoices");
        assertTrue(inv.startDocumentPick(), "Upload Invoice → \"Document\" should open the system file picker. Screen: " + inv.describeScreen());
        p.dismissPermissionPrompts();
        assertTrue(inv.pickSystemFile(name + ".pdf", Duration.ofSeconds(45)), "The system file picker should offer " + name
                + ".pdf (pushed to " + InvoicesPage.DEVICE_DIR + "): " + inv.pickerSeen());
        String out = inv.uploadOutcome(Duration.ofSeconds(60));
        System.out.println(">>> 6-page PDF: " + out);
        if ("preview".equals(out)) {
            inv.back();
            fail("FINDING: a 6-page PDF was NOT refused — it was uploaded and read (preview closed, nothing sent to accounts)");
        }
        assertEquals("rejected: PDF has 6 pages. Maximum allowed is 5 pages.", out, "The page-limit refusal");
        inv.tapDialogButton("OK");
        assertTrue(inv.isList(Duration.ofSeconds(10)), "Back on INVOICES after OK");
    }

    @Test
    @Order(4)
    @DisplayName("AIN-12 · A wrong file type (user1; web INV-02 \"Only PDF, JPG, or PNG files are allowed\"): a .txt pushed like the PDFs — the Document picker's MIME list includes text/plain, and the app should refuse it before any upload; an upload is the finding (SWEEP deletes it if it ever reaches Inbox)")
    void wrongFileType() {
        requireDataChanges("pushes a .txt to user1's device and picks it (Android has no type check: it may go to S3 / OCR; the preview is then closed unsent)");
        Phone p = dev("user1");
        String name = "E2EA-" + run() + "-" + stamp() + "-TXT";
        Path txt = Paths.get("build", "invoices", name + ".txt");
        try {
            InvoicesPage.writeText(txt, "e2e Android: not an invoice (wrong file type check), run " + run() + "\n");
        } catch (IOException e) {
            fail("Couldn't write " + txt + ": " + e.getMessage());
        }
        String err = InvoicesPage.pushToDevice(p.udid, txt);
        assertTrue(err.isEmpty(), "adb couldn't push " + txt.getFileName() + ": " + err);

        InvoicesPage inv = invoices(p, "My Invoices");
        assertTrue(inv.startDocumentPick(), "Upload Invoice → \"Document\" should open the system file picker. Screen: " + inv.describeScreen());
        p.dismissPermissionPrompts();
        boolean offered = inv.pickSystemFile(name + ".txt", Duration.ofSeconds(45));
        if (!offered) {
            // One try (parent session, 24 Nov): the app's Document MIME list includes text/plain, so the picker should offer
            // the .txt. A miss fails with what the picker showed (pickSystemFile has already left it).
            record("wrongType", Map.of("run", run(), "file", name + ".txt", "offered", false, "picker", inv.pickerSeen()));
            fail("The system file picker doesn't offer " + name + ".txt (pushed to " + InvoicesPage.DEVICE_DIR + "; the app's Document MIME "
                    + "list includes text/plain): " + inv.pickerSeen());
        }
        String out = inv.uploadOutcome(Duration.ofSeconds(120));
        System.out.println(">>> " + name + ".txt picked: " + out);
        record("wrongType", Map.of("run", run(), "file", name + ".txt", "offered", true, "outcome", out));
        if (out.startsWith("rejected")) {
            inv.tapDialogButton("OK");
            assertTrue(inv.isList(Duration.ofSeconds(10)), "Back on INVOICES after the refusal");
            return;
        }
        if (out.startsWith("failed")) inv.tapDialogButton("Cancel"); // never "Continue" (it would create an invoice)
        else if ("preview".equals(out)) inv.back();                   // never "Send to Accounts"
        else inv.back();
        uploads.add(Map.of("slot", "user1", "key", name, "type", "txt"));
        record("uploads", Map.of("run", run(), "items", uploads, "at", Instant.now().toString()));
        fail("FINDING: a .txt is not refused on Android — the Document picker offered " + name + ".txt and the app uploaded it (S3 + OCR) instead of "
                + "refusing it (the web says \"Only PDF, JPG, or PNG files are allowed\"): " + out);
    }

    @Test
    @Order(5)
    @DisplayName("AIN-03 · user1 uploads this run's two invoice PDFs: \"Invoice Uploaded\" → \"Send to Accounts\" → \"Against Purchase Order\" → \"Confirm & Send\"; My Invoices lists each (Pending, No PO); the web Inbox has them")
    void upload() {
        requireDataChanges("uploads this run's two generated invoices and sends them to accounts (kept, as iOS)");
        List<String> ks = files();
        Phone p = dev("user1");
        List<String> said = new ArrayList<>();
        for (String key : ks) {
            String shownName = uploadAs(p, key, InvoicesPage.AGAINST_PO);
            soft(shownName.contains(key), "\"Invoice Uploaded\" names the file " + key + ".pdf: '" + shownName + "'");
            said.add(key + " sent");
        }
        uploaded = true;

        InvoicesPage inv = invoices(p, "My Invoices");
        List<String> rows = new ArrayList<>();
        for (String key : ks) {
            inv.search(key);
            InvoicesPage.Row r = inv.rowWith(key, Duration.ofSeconds(20));
            rows.add(key + ": " + r);
            assertNotNull(r, "My Invoices should list " + key + " (the OCR reads its number). Screen: " + inv.describeScreen());
            soft(r.approval().startsWith("Pending"), key + ": the row reads Pending: " + r);
            soft("No PO".equals(r.po()), key + ": no PO linked yet (\"No PO\"): " + r);
            // InvoiceListAdapter: vendor = supplierName, else "Unknown"; description = description, else supplierName. A vendor of
            // "Unknown" while the supplier shows as the description means the reading left supplierName empty (24 Nov).
            soft(r.vendor().contains("e2e Android Supplier"), key + ": FINDING: the row's vendor should be the PDF's supplier \"e2e Android "
                    + "Supplier Ltd\" but reads \"" + r.vendor() + "\"" + (r.description().contains("e2e Android Supplier")
                    ? " (the supplier shows as the description, so the reading left supplierName empty)" : "") + ": " + r);
        }
        inv.clearSearch();
        List<WebSteps.Step> checks = new ArrayList<>();
        for (String key : ks) checks.add(WebSteps.step("inInbox", key));
        List<Object> inbox = web(WEB_KIT, "the uploads in the web Invoice Inbox", checks.toArray(new WebSteps.Step[0]));
        System.out.println(">>> " + said + " · rows " + rows + " · web Inbox " + inbox);
        for (int i = 0; i < ks.size(); i++) soft(Boolean.TRUE.equals(inbox.get(i)), ks.get(i) + " isn't in the web Invoice Inbox");
        assertSoft();
    }

    @Test
    @Order(6)
    @DisplayName("AIN-13 · The reading (web INV-05): the \"Invoice Uploaded\" sheet's fields vs each PDF (Android hides them: only the file shows — checked as shown); after Confirm & Send, My Invoices and the web Inbox review read each PDF's number, supplier, invoice / due date and gross")
    void readingMatchesPdf() {
        needUploads();
        List<String> wrong = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (String key : keys) {
            Map<String, Object> f = facts.get(key);
            Map<String, String> pv = previews.getOrDefault(key, Map.of());
            if (pv.isEmpty()) {
                seen.add(key + " sheet: file name only (the app hides the extracted fields)");
                continue;
            }
            seen.add(key + " sheet: " + pv);
            DateTimeFormatter shown = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.US);
            if (!pv.get("Invoice #").equalsIgnoreCase(key)) wrong.add(key + " sheet Invoice #: '" + pv.get("Invoice #") + "'");
            if (!pv.get("Supplier").toLowerCase().contains(SUPPLIER.toLowerCase())) wrong.add(key + " sheet Supplier: '" + pv.get("Supplier") + "'");
            if (Math.abs(money(pv.get("Gross Amount")) - (double) f.get("gross")) > 0.005) wrong.add(key + " sheet Gross Amount: '" + pv.get("Gross Amount") + "'");
            for (String[] dt : new String[][]{{"Invoice Date", "invoiceDate"}, {"Due Date", "dueDate"}}) {
                String want = shown.format(LocalDate.parse(String.valueOf(f.get(dt[1]))));
                if (!pv.get(dt[0]).equalsIgnoreCase(want)) wrong.add(key + " sheet " + dt[0] + ": '" + pv.get(dt[0]) + "', the PDF says " + want);
            }
            String po = pv.getOrDefault("PO Number", "");
            if (!po.isEmpty() && !"—".equals(po)) wrong.add(key + " sheet PO Number: '" + po + "' (the PDF has none)");
        }

        InvoicesPage inv = invoices(dev("user1"), "My Invoices");
        for (String key : keys) {
            Map<String, Object> f = facts.get(key);
            inv.search(key);
            InvoicesPage.Row r = inv.rowWith(key, Duration.ofSeconds(20));
            if (r == null) {
                wrong.add(key + ": My Invoices doesn't list it by its number");
                continue;
            }
            if (!r.number().equalsIgnoreCase(key)) wrong.add(key + " row number: '" + r.number() + "'");
            if (!r.vendor().toLowerCase().contains(SUPPLIER.toLowerCase())) wrong.add(key + " row vendor: '" + r.vendor() + "'");
            if (Math.abs(money(r.gross()) - (double) f.get("gross")) > 0.005) wrong.add(key + " row GROSS: '" + r.gross() + "', the PDF says " + f.get("gross"));
            if (inv.openRow(key)) {
                seen.add(key + " detail: vendor '" + inv.detailField("tvVendorName") + "' gross '" + inv.detailField("tvGrossAmount") + "' dates '"
                        + inv.detailField("tvInvoiceDate") + "' / '" + inv.detailField("tvDueDate") + "' (Android doesn't send the dates; printed only)");
                inv.back();
                inv.isList(Duration.ofSeconds(15));
            }
        }
        inv.clearSearch();

        List<WebSteps.Step> steps = new ArrayList<>();
        for (String key : keys) steps.add(WebSteps.from("./invoices.mjs", "reading", key));
        List<Object> res = web(WEB_KIT, "the web Inbox review's reading of " + keys, steps.toArray(new WebSteps.Step[0]));
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            Map<String, Object> f = facts.get(key);
            Map<String, Object> v = map(res.get(i));
            String supplier = String.valueOf(v.get("pendingNote")).isBlank() || "null".equals(String.valueOf(v.get("pendingNote")))
                    ? String.valueOf(v.get("vendor")) : String.valueOf(v.get("pendingNote"));
            seen.add(key + " web: no. '" + v.get("number") + "' · supplier '" + supplier + "' · dates " + v.get("invoiceDate") + " / " + v.get("dueDate")
                    + " · " + v.get("net") + " + " + v.get("tax") + " = " + v.get("gross"));
            if (!String.valueOf(v.get("number")).equalsIgnoreCase(key)) wrong.add(key + " web number: '" + v.get("number") + "'");
            if (!supplier.toLowerCase().contains(SUPPLIER.toLowerCase())) wrong.add(key + " web supplier: '" + supplier + "'");
            if (!String.valueOf(f.get("invoiceDate")).equals(String.valueOf(v.get("invoiceDate")))) wrong.add(key + " web invoice date: '" + v.get("invoiceDate") + "', the PDF says " + f.get("invoiceDate"));
            if (!String.valueOf(f.get("dueDate")).equals(String.valueOf(v.get("dueDate")))) wrong.add(key + " web due date: '" + v.get("dueDate") + "', the PDF says " + f.get("dueDate"));
            if (Math.abs(money(v.get("gross")) - (double) f.get("gross")) > 0.005) wrong.add(key + " web gross: '" + v.get("gross") + "', the PDF says " + f.get("gross"));
        }
        System.out.println(">>> the reading: " + String.join(" | ", seen));
        record("reading", Map.of("run", run(), "seen", seen, "wrong", wrong));
        assertTrue(wrong.isEmpty(), "The reading differs from the PDFs: " + String.join(" · ", wrong) + " (seen: " + String.join(" | ", seen) + ")");
    }

    @Test
    @Order(7)
    @DisplayName("AIN-04 · The creator's detail of an Inbox invoice (user1): its number, \"Inbox\" / \"No PO\", the file + \"Tap to open\", PAYMENT METHOD (the OCR's, else BACS — printed), Delete and Query (no Approve / Reject), History")
    void creatorDetail() {
        needUploads();
        String key = keys.get(0);
        InvoicesPage inv = invoices(dev("user1"), "My Invoices");
        inv.search(key);
        assertTrue(inv.openRow(key), key + " should open. Screen: " + inv.describeScreen());
        List<String> badges = inv.badges();
        System.out.println(">>> " + key + " · title '" + inv.toolbarTitle() + "' · badges " + badges + " · file '" + inv.attachmentLabel()
                + "' · pay '" + inv.payMethod() + "'");
        soft(inv.toolbarTitle().equalsIgnoreCase(key), "The title is the invoice number " + key + ": '" + inv.toolbarTitle() + "'");
        soft(badges.contains("Inbox"), "Status badge \"Inbox\" after Confirm & Send: " + badges);
        soft(badges.contains("No PO"), "\"No PO\" badge: " + badges);
        soft(inv.attachmentLabel().contains(key), "The attachment is " + key + ".pdf: '" + inv.attachmentLabel() + "'");
        assertEquals("Tap to open", inv.attachmentHint(), "Attachment hint (not tapped: it opens another app)");
        // Against Purchase Order sends the OCR's pay_method when it read one, else "bacs"; the detail shows it upper-cased.
        String pay = inv.payMethod();
        System.out.println(">>> " + key + " PAYMENT METHOD (Against Purchase Order → the OCR's pay_method, else bacs): '" + pay + "'");
        assertTrue(pay.matches("[A-Z_]+"), "PAYMENT METHOD shows the sent pay method upper-cased (OCR's, else BACS): '" + pay + "'");
        assertTrue(inv.actionShown("btnDelete"), "The creator has Delete while the invoice is in Inbox");
        assertTrue(inv.actionShown("btnQuery"), "The creator has Query");
        assertFalse(inv.actionShown("btnApprove") || inv.actionShown("btnReject"), "No Approve / Reject before it's sent for approval");
        assertTrue(inv.openHistory(), "History should open its sheet");
        soft(inv.historySubtitle().equalsIgnoreCase(key), "History subtitle = the invoice number: '" + inv.historySubtitle() + "'");
        inv.back();
        assertSoft();
    }

    // ------------------------------------------------------------ approval

    @Test
    @Order(8)
    @DisplayName("AIN-05 · The web accepts invoice 1 and sends it for approval: user2's open Approval Queue lists it live (\"Pending (0/1)\"); user2 approves (no confirm) → it leaves the queue; user1 reads Approved")
    void approveInvoice1() {
        needUploads();
        assertNotNull(dept, "SEED didn't read user1's department");
        String key = keys.get(0);
        Phone p2 = dev("user2");
        InvoicesPage a = invoices(p2, "Approval Queue");
        boolean[] live = {false};
        List<Object> res = webWhile("accept " + key + " and send it for approval", () -> {
            if (!live[0] && a.rowWith(key, Duration.ZERO) != null) live[0] = true;
        }, acceptAndSend(key));
        Map<String, Object> r = sent(res);
        if (!live[0]) live[0] = a.rowWith(key, Duration.ofSeconds(25)) != null;
        InvoicesPage.Row row = a.rowWith(key, Duration.ofSeconds(2));
        if (row == null) {
            a.openTab("Approval Queue");
            row = a.rowWith(key, Duration.ofSeconds(10));
        }
        System.out.println(">>> user2's queue: " + (live[0] ? "live " : "after reopening ") + row);
        requireRole(row != null, key + " isn't in " + p2.who().name() + "'s Approval Queue — user2 must be invoice level 1 of " + dept);
        soft(live[0], key + " reached user2's open Approval Queue only after reopening it (not live)");
        soft("Pending (0/1)".equals(row.approval()), "Queue row reads \"Pending (0/1)\": " + row);

        assertTrue(a.openRow(key), "user2 should open " + key);
        List<String> badges = a.badges();
        System.out.println(">>> user2's detail badges " + badges);
        soft(badges.contains("Pending 0/1"), "Detail badge \"Pending 0/1\": " + badges);
        soft(a.approvalChainShown(), "\"APPROVAL CHAIN\" should show");
        requireRole(a.actionShown("btnApprove") && a.actionShown("btnReject"), "user2 should have Approve / Reject on " + key);
        assertTrue(a.approve(), "Approve (no confirmation) → \"Invoice approved\" and the detail closes. Screen: " + a.describeScreen());
        soft(a.rowGone(key, Duration.ofSeconds(15)), key + " should leave user2's Approval Queue");

        InvoicesPage c = invoices(dev("user1"), "My Invoices");
        c.search(key);
        InvoicesPage.Row mine = c.rowWith(key, Duration.ofSeconds(20));
        assertNotNull(mine, "My Invoices should list " + key);
        assertTrue(c.openRow(key), "user1 should open " + key);
        List<String> state = c.badges();
        System.out.println(">>> user1's row " + mine + " · detail " + state);
        assertTrue(state.stream().anyMatch(b -> List.of("Approved", "In Entry", "Ready to Pay", "Paid", "Posted").contains(b)),
                "After the only level approves, the detail reads Approved (or In Entry): " + state);
        soft("Approved".equals(mine.approval()), "user1's row reads \"Approved\" (iOS): " + mine
                + (state.contains("In Entry") ? " — FINDING: Android labels an approved invoice in Entry \"Pending\" in the list" : ""));
        c.back();
        assertSoft();
    }

    @Test
    @Order(9)
    @DisplayName("AIN-06 · The web accepts invoice 2 and sends it; user2 rejects it (\"Reject Invoice\" stays open on a blank reason): user1 reads Rejected, REJECTION REASON and \"By user2\"")
    void rejectInvoice2() {
        needUploads();
        assertNotNull(dept, "SEED didn't read user1's department");
        String key = keys.get(1);
        String reason = "e2e Android reject invoice " + run();
        Map<String, Object> r = sent(web(WEB_KIT, "accept " + key + " and send it for approval", acceptAndSend(key)));

        Phone p2 = dev("user2");
        InvoicesPage a = invoices(p2, "Approval Queue");
        requireRole(a.rowWith(key, Duration.ofSeconds(20)) != null, key + " isn't in " + p2.who().name() + "'s Approval Queue (web: " + r.get("said") + ")");
        assertTrue(a.openRow(key), "user2 should open " + key);
        assertTrue(a.openReject(), "Reject should open \"Reject Invoice\"");
        a.tapPositive();
        assertTrue(a.hasText("Reject Invoice", Duration.ofSeconds(2)) && a.dialogInput() != null,
                "\"Reject\" with no reason must stay open (\"Reason is required\")");
        assertTrue(a.typeDialogInput(reason), "The reason box should take text");
        a.tapPositive();
        assertTrue(a.isList(Duration.ofSeconds(40)), "Reject → \"Invoice rejected\" and the detail closes. Screen: " + a.describeScreen());

        Phone p1 = dev("user1");
        InvoicesPage c = invoices(p1, "My Invoices");
        c.search(key);
        InvoicesPage.Row row = c.rowWith(key, Duration.ofSeconds(20));
        assertNotNull(row, "My Invoices should list " + key);
        assertEquals("Rejected", row.approval(), "user1's row: " + row);
        assertTrue(c.openRow(key), "user1 should open " + key);
        String said = c.rejectionReason();
        String by = c.rejectedBy();
        System.out.println(">>> REJECTION REASON '" + said + "' · '" + by + "'");
        soft(said.contains(reason), "REJECTION REASON shows \"" + reason + "\": '" + said + "'");
        soft(by.startsWith("By ") && by.contains(p2.who().name()), "\"By " + p2.who().name() + "\": '" + by + "'");
        c.back();
        assertSoft();
    }

    /**
     * Web: Inbox → Accept (department, today) → Pre-approval → tick it → bulk "Send for Approval"
     * (tools/web-steps/invoices.mjs acceptAndSendPill, as AIN-08). The iOS kit's acceptAndSend sends through
     * Pre-approval → Review → Confirm Match, and web 10.0.8 offers no "Review" on a no-PO row (24 Nov: AIN-05 and AIN-06
     * timed out waiting for it). It throws when the invoice isn't accepted or doesn't reach the web Approval Queue.
     */
    private WebSteps.Step acceptAndSend(String key) {
        return WebSteps.from("./invoices.mjs", "acceptAndSendPill", key, dept);
    }

    /** acceptAndSendPill's result, with "said" (what the web did) for the messages. */
    private Map<String, Object> sent(List<Object> res) {
        Map<String, Object> r = new java.util.LinkedHashMap<>(map(res.get(0)));
        r.put("said", r.get("accepted") + "; web Approval Queue: \"" + r.get("row") + "\" (" + r.get("pill") + ")");
        System.out.println(">>> web: " + r.get("said"));
        assertTrue(r.get("row") != null && !String.valueOf(r.get("row")).isBlank(), "Web accept + send: " + r.get("said"));
        return r;
    }

    @Test
    @Order(10)
    @DisplayName("AIN-07 · No accountant pipeline on Android (user1): Account Hub → \"Available on web only\"; INVOICES has no Inbox, Pre-approval, Hold, Invoice Entry, Post or Override")
    void noAccountantPipeline() {
        Phone p = dev("user1");
        // The Account Hub row shows only with Account Hub viewing access, which the web grid can't give (iOS IAH-01): the
        // dialog is checked on whichever user has the row; the INVOICES check below stays on user1 (crew).
        List<String> rows = new ArrayList<>();
        Phone h = phoneWithToolRow("Account Hub", rows, "user1", "user2");
        assertNotNull(h, "Neither connected user has the Tools row \"Account Hub\" (no web grid column can give it): " + String.join(" · ", rows));
        openTool(h, "Account Hub");
        InvoicesPage page = new InvoicesPage(h.driver);
        assertTrue(page.hasText("Available on web only", Duration.ofSeconds(8)), h.slot + ": Account Hub should say \"Available on web only\". Screen: "
                + page.describeScreen());
        page.tapDialogButton("OK");
        InvoicesPage inv = invoices(p, "Approval Queue");
        List<String> seen = new ArrayList<>();
        for (String tab : InvoicesPage.TABS) {
            inv.openTab(tab);
            seen.addAll(inv.screenTexts());
        }
        for (String t : new String[]{"Inbox", "Invoice Inbox", "Pre-approval", "Invoices Pre-approval", "Hold for Query", "Invoice Entry",
                "Post to Ledger", "Override", "Posted Invoices", "Invoice Register"}) {
            assertFalse(seen.contains(t), "\"" + t + "\" is accountant-only (web) and shouldn't be on Android's INVOICES");
        }
    }

    // ------------------------------------------------------------ processing options, payment runs, My Department (22 Nov)

    @Test
    @Order(11)
    @DisplayName("AIN-08 · Processing options (user1): \"Send to Accounts\" / \"Select the invoice type to determine the payment route.\" — one invoice as Wire Request, one as Cheque Request: rows \"No PO · Urgent Wire Request\" / \"No PO · Cheque Request\", PAYMENT METHOD WIRE / CHEQUE; the web Inbox reads \"Wire Transfer\" / \"Cheque\", and after Accept + Send for Approval the web queue \"Urgent Wire Request\" / \"Cheque Request\"")
    void processingOptions() {
        requireDataChanges("uploads a Wire Request and a Cheque Request invoice; the web accepts them and sends them for approval");
        assertNotNull(dept, "SEED didn't read user1's department");
        Phone p = dev("user1");
        String w = makeFile(p, "W", 300.0);
        String q = makeFile(p, "Q", 400.0);
        uploadAs(p, w, InvoicesPage.WIRE);
        List<String> sheet = new ArrayList<>(lastSheet);
        uploadAs(p, q, InvoicesPage.CHEQUE);
        System.out.println(">>> \"Send to Accounts\" sheet: " + sheet);
        for (String t : new String[]{"Send to Accounts", "Select the invoice type to determine the payment route.", "Against Purchase Order",
                "Standard invoice matched to an existing PO", "Cheque Request", "Payment via cheque — no PO required", "Wire Request",
                "Urgent wire transfer — requires override approval"}) {
            assertTrue(sheet.contains(t), "The type sheet shows \"" + t + "\": " + sheet);
        }

        InvoicesPage inv = invoices(p, "My Invoices");
        String[][] want = {{w, "No PO · Urgent Wire Request", "WIRE"}, {q, "No PO · Cheque Request", "CHEQUE"}};
        for (String[] e : want) {
            inv.search(e[0]);
            InvoicesPage.Row r = inv.rowWith(e[0], Duration.ofSeconds(20));
            assertNotNull(r, "My Invoices should list " + e[0] + ". Screen: " + inv.describeScreen());
            assertEquals(e[1], r.approval(), e[0] + ": the row's badge (wire / cheque always read \"No PO · … Request\")");
            assertTrue(inv.openRow(e[0]), e[0] + " should open");
            List<String> badges = inv.badges();
            String pay = inv.payMethod();
            System.out.println(">>> " + e[0] + " row " + r + " · detail badges " + badges + " · PAYMENT METHOD '" + pay + "'");
            soft(badges.contains(e[1]), e[0] + ": the detail badge \"" + e[1] + "\": " + badges);
            assertEquals(e[2], pay, e[0] + ": PAYMENT METHOD (the sent pay_method, upper-cased)");
            inv.back();
            inv.isList(Duration.ofSeconds(15));
        }
        inv.clearSearch();

        List<Object> res = web(WEB_KIT, "Inbox Payment Method, then Accept + Send for Approval for " + w + " and " + q,
                WebSteps.from("./invoices.mjs", "reviewPayMethod", w),
                WebSteps.from("./invoices.mjs", "reviewPayMethod", q),
                WebSteps.from("./invoices.mjs", "acceptAndSendPill", w, dept),
                WebSteps.from("./invoices.mjs", "acceptAndSendPill", q, dept));
        Map<String, Object> rw = map(res.get(0));
        Map<String, Object> rq = map(res.get(1));
        Map<String, Object> sw = map(res.get(2));
        Map<String, Object> sq = map(res.get(3));
        System.out.println(">>> web Inbox: " + w + " '" + rw.get("payMethod") + "' (" + rw.get("value") + ") · " + q + " '" + rq.get("payMethod") + "' ("
                + rq.get("value") + ") · queue: " + w + " '" + sw.get("pill") + "' / " + q + " '" + sq.get("pill") + "'");
        record("processing", Map.of("run", run(), "wire", w, "cheque", q, "web", res));
        assertEquals("Wire Transfer", rw.get("payMethod"), w + ": the web Inbox review's Payment Method");
        assertEquals("Cheque", rq.get("payMethod"), q + ": the web Inbox review's Payment Method");
        assertTrue(String.valueOf(sw.get("pill")).contains("Urgent Wire Request"), w + ": the web Approval Queue pill: " + sw);
        assertTrue(String.valueOf(sq.get("pill")).contains("Cheque Request"), q + ": the web Approval Queue pill: " + sq);
        assertSoft();
    }

    @Test
    @Order(12)
    @DisplayName("AIN-14 · \"Payment Runs\" only for run signers (iOS IINV-21): with Run Authorization Level 1 = user2 (web), user1 (crew, on no level) has no \"Payment Runs\" on the Approval Queue tab; user2 has it there (and only there)")
    void paymentRunsOnlyForSigners() {
        requireDataChanges("sets Run Authorization to one level, Level 1 = user2, on the web (put back by SWEEP)");
        Phone p1 = dev("user1");
        DeviceUser u1 = p1.who();
        boolean accountant = u1.admin() && u1.designation().toLowerCase().matches(".*(production accountant|financial controller).*");
        assertFalse(accountant, "user1 (" + u1 + ") is an accountant (project admin + Production accountant / Financial controller): the app shows "
                + "\"Payment Runs\" to every accountant whatever the levels — connect a crew login as user1");
        ensureRunLevel();
        InvoicesPage c = invoices(p1, "Approval Queue");
        boolean u1Has = c.paymentRunsButtonShown(Duration.ofSeconds(4));
        Phone p2 = dev("user2");
        InvoicesPage a = invoices(p2, "Approval Queue");
        boolean u2Has = a.paymentRunsButtonShown(Duration.ofSeconds(10));
        System.out.println(">>> \"Payment Runs\" on the Approval Queue tab: user1 " + u1Has + " · user2 " + u2Has);
        assertFalse(u1Has, "user1 is on no Run Authorization level and must not get \"Payment Runs\". Screen: " + c.describeScreen());
        assertTrue(u2Has, "user2 (Level 1) should get \"Payment Runs\" on the Approval Queue tab. Screen: " + a.describeScreen());
        assertTrue(a.openTab("My Invoices"), "My Invoices should open");
        soft(!a.paymentRunsButtonShown(Duration.ofSeconds(2)), "\"Payment Runs\" should show on the Approval Queue tab only");
        assertSoft();
    }

    @Test
    @Order(13)
    @DisplayName("AIN-09 · A payment run approved on Android (user2): the web makes user2 Run Authorization Level 1 (recorded, put back by SWEEP), posts this run's invoice and creates a BACs run for it alone (\"1 Selected\"); Approval Queue → \"Payment Runs\" → card \"BACS\" / \"Pending (0/1)\" → Approve (no confirm) → it leaves the list; the web reads \"Approved\"")
    void approvePaymentRun() {
        requireDataChanges("sets Run Authorization (put back by SWEEP), posts an invoice, creates a payment run and approves it (an approved run can't be undone)");
        assertNotNull(dept, "SEED didn't read user1's department");
        Phone p1 = dev("user1");
        Phone p2 = dev("user2");
        ensureRunLevel();
        String key = makeFile(p1, "R1", 50.0);
        uploadAs(p1, key, InvoicesPage.AGAINST_PO);
        String run = makeRun(key, gross(50.0));

        InvoicesPage a = runsScreen(p2);
        InvoicesPage.RunCard c = cardFor(a, run);
        System.out.println(">>> user2's runs: " + a.runCards());
        assertNotNull(c, run + " isn't in " + p2.who().name() + "'s \"Runs awaiting your approval\". Screen: " + a.describeScreen());
        assertEquals("BACS", c.method(), "The card's method chip");
        assertEquals("Pending (0/1)", c.pill(), "The card's approval pill (one level)");
        soft("1 invoices".equals(c.count()), "The card counts one invoice (\"%d invoices\"): '" + c.count() + "'");
        assertTrue(a.openRunCard(run), run + " should open its detail. Screen: " + a.describeScreen());
        List<String> status = a.runStatus();
        List<String> chain = a.runChain();
        List<String> invs = a.runInvoices();
        System.out.println(">>> " + run + " · title '" + a.toolbarTitle() + "' · status " + status + " · tier '" + a.tierProgress() + "' · chain " + chain
                + " · invoices " + invs);
        soft(a.toolbarTitle().equalsIgnoreCase(run), "The title is the run number: '" + a.toolbarTitle() + "'");
        soft(status.contains("Pending"), "Status \"Pending\": " + status);
        soft("0 / 1".equals(a.tierProgress()), "TIER \"0 / 1\": '" + a.tierProgress() + "'");
        soft(chain.contains("Tier 1") && chain.contains("Awaiting your approval"), "Approval chain \"Tier 1\" · \"Awaiting your approval\": " + chain);
        soft(invs.stream().anyMatch(t -> t.contains(key)), "\"Invoices in this run\" lists " + key + ": " + invs);
        assertTrue(a.actionShown("btnApprove"), "user2 (Level 1) is offered Approve");
        assertTrue(a.approveRun(), "Approve (no confirmation) → \"Run approved\" and the detail closes. Screen: " + a.describeScreen());
        a.waitRunsLoaded(Duration.ofSeconds(30));
        soft(a.runCard(run, Duration.ofSeconds(5)) == null, run + " should leave \"Runs awaiting your approval\": " + a.runCards());

        Map<String, Object> st = map(web(WEB_KIT, "Active Runs: " + run, WebSteps.from("./invoices.mjs", "runState", run)).get(0));
        System.out.println(">>> web Active Runs " + run + ": '" + st.get("row") + "'");
        assertTrue(String.valueOf(st.get("row")).contains("Approved"), "The web's Active Runs should read \"Approved\" for " + run + ": " + st);
        assertSoft();
    }

    @Test
    @Order(14)
    @DisplayName("AIN-10 · A payment run rejected on Android (user2): an empty reason should give a message (the app silently does nothing); with a reason → \"Reject run\" → it leaves the list; the web reads \"Rejected\" with who and why; then the web cancels the run (\"Cancel payment run?\" → Cancel run)")
    void rejectPaymentRun() {
        requireDataChanges("posts an invoice, creates a payment run, rejects it, and the web cancels it");
        assertNotNull(dept, "SEED didn't read user1's department");
        Phone p1 = dev("user1");
        Phone p2 = dev("user2");
        ensureRunLevel();
        String key = makeFile(p1, "R2", 60.0);
        uploadAs(p1, key, InvoicesPage.AGAINST_PO);
        String run = makeRun(key, gross(60.0));
        String reason = "e2e Android run reject " + run();

        InvoicesPage a = runsScreen(p2);
        InvoicesPage.RunCard c = cardFor(a, run);
        assertNotNull(c, run + " isn't in " + p2.who().name() + "'s \"Runs awaiting your approval\": " + a.runCards());
        assertTrue(a.openRunCard(run), run + " should open its detail");
        assertTrue(a.openRunReject(), "Reject should show the reason form. Screen: " + a.describeScreen());
        soft(a.hasText("Reason for rejection *", Duration.ofSeconds(2)), "The form's label \"Reason for rejection *\"");
        a.tapRejectRun();
        boolean message = a.hasTextMatching("(?i).*(required|cannot be empty|please enter|enter a reason).*", Duration.ofSeconds(3));
        boolean stayed = a.runRejectFormShown() && !a.leftRunDetail(Duration.ZERO);
        System.out.println(">>> \"Reject run\" with an empty reason: message=" + message + " stayed=" + stayed + " · screen: " + a.describeScreen());
        assertTrue(stayed, "An empty reason must not reject the run. Screen: " + a.describeScreen());
        soft(message, "\"Reject run\" with an empty reason shows no message — the app silently does nothing (if (reason.isNotBlank())). Screen: "
                + a.describeScreen());
        a.typeRunReason(reason);
        a.tapRejectRun();
        assertTrue(a.leftRunDetail(Duration.ofSeconds(40)), "\"Reject run\" with a reason → \"Run rejected\" and the detail closes. Screen: " + a.describeScreen());
        a.waitRunsLoaded(Duration.ofSeconds(30));
        soft(a.runCard(run, Duration.ofSeconds(5)) == null, run + " should leave \"Runs awaiting your approval\": " + a.runCards());

        List<Object> res = web(WEB_KIT, "Active Runs: " + run + ", then cancel it",
                WebSteps.from("./invoices.mjs", "runState", run),
                WebSteps.from("./invoices.mjs", "cancelRun", run, key));
        Map<String, Object> st = map(res.get(0));
        Map<String, Object> cancel = map(res.get(1));
        System.out.println(">>> web " + run + ": '" + st.get("row") + "' · banner '" + st.get("banner") + "' · cancel " + cancel);
        record("runs", runsMade);
        assertTrue(String.valueOf(st.get("row")).contains("Rejected"), "The web's Active Runs should read \"Rejected\" for " + run + ": " + st);
        String banner = String.valueOf(st.get("banner"));
        soft(banner.contains(p2.who().name()) && banner.contains(reason), "The run's banner says who (" + p2.who().name() + ") and why (\"" + reason + "\"): '" + banner + "'");
        assertEquals("", String.valueOf(cancel.get("row")), "The cancelled run should leave Active Runs: " + cancel);
        assertFalse(String.valueOf(cancel.get("backInOpenItems")).isEmpty(), key + " should be back in Open Items after the cancel: " + cancel);
        assertSoft();
    }

    @Test
    @Order(15)
    @DisplayName("AIN-11 · My Department (user1): lists user1's own department, including an invoice of that department raised by someone else (user2 uploads it; when user2 is in another department the web accepts it into user1's)")
    void myDepartment() {
        requireDataChanges("user2 uploads one invoice (the web accepts it into user1's department when user2's is another)");
        assertNotNull(dept, "SEED didn't read user1's department");
        Phone p2 = dev("user2");
        String dept2 = departmentOf(p2);
        String key = makeFile(p2, "M", 70.0);
        uploadAs(p2, key, InvoicesPage.AGAINST_PO);
        String webSaid = "not needed (user2 is in " + dept2 + " too)";
        if (!dept2.equalsIgnoreCase(dept)) {
            Map<String, Object> r = map(web(WEB_KIT, "accept " + key + " into " + dept, WebSteps.from("./invoices.mjs", "acceptOnly", key, dept)).get(0));
            webSaid = String.valueOf(r.get("said"));
        }
        System.out.println(">>> " + key + " by user2 (" + dept2 + ") · web: " + webSaid);

        Phone p1 = dev("user1");
        InvoicesPage inv = invoices(p1, "My Department");
        List<InvoicesPage.Row> all = inv.rows();
        System.out.println(">>> user1's My Department (" + dept + "): " + all);
        soft(all.stream().allMatch(r -> r.dept().isEmpty() || r.dept().equalsIgnoreCase(dept)), "My Department lists only " + dept + ": " + all);
        inv.search(key);
        InvoicesPage.Row row = inv.rowWith(key, Duration.ofSeconds(20));
        assertNotNull(row, "user1's My Department should list " + key + " (" + dept + ", raised by " + p2.who().name() + "). Screen: " + inv.describeScreen());
        soft(row.dept().equalsIgnoreCase(dept), key + "'s department reads " + dept + ": " + row);
        assertTrue(inv.openRow(key), key + " should open");
        String by = inv.createdBy();
        System.out.println(">>> " + key + " CREATED BY '" + by + "'");
        soft(by.contains(p2.who().name()), key + " was raised by user2 (" + p2.who().name() + "): '" + by + "'");
        soft(!inv.actionShown("btnDelete"), "user1 isn't the creator: no Delete on " + key);
        inv.back();
        assertTrue(inv.openTab("My Invoices"), "My Invoices should open");
        inv.search(key);
        assertTrue(inv.rowGone(key, Duration.ofSeconds(6)), "user1's My Invoices must not list user2's " + key + ": " + inv.rows());
        inv.clearSearch();
        assertSoft();
    }

    // ------------------------------------------------------------ SWEEP

    @Test
    @Order(99)
    @DisplayName("SWEEP · Puts Run Authorization back exactly as recorded; deletes this run's uploads still in Inbox (each creator's Delete); approved / rejected invoices, sent wire / cheque, posted run invoices, the approved run, the vendor Accept made, Viewing and the invoice level stay")
    void sweep() {
        requireDataChanges("puts Run Authorization back and deletes this run's invoices that are still in Inbox");
        String levelsSaid = "not changed by this kit";
        Object levels = KitState.read(STATE).get("runLevels");
        if (levels instanceof List<?> l) {
            Map<String, Object> r = map(web(WEB_KIT, "Run Authorization back as recorded",
                    WebSteps.from("./invoices.mjs", "restoreRunLevels", l)).get(0));
            levelsSaid = r.get("said") + " → " + r.get("now");
            if (Boolean.TRUE.equals(r.get("same"))) {
                record("runLevels", null);
            } else {
                soft(false, "Run Authorization is NOT back as recorded (" + l + "): " + r);
            }
        }
        List<String> deleted = new ArrayList<>();
        List<String> kept = new ArrayList<>();
        for (Map<String, Object> u : uploads) {
            String slot = String.valueOf(u.get("slot"));
            String key = String.valueOf(u.get("key"));
            InvoicesPage inv = invoices(dev(slot), "My Invoices");
            inv.search(key);
            if (inv.rowWith(key, Duration.ofSeconds(10)) == null || !inv.openRow(key)) {
                kept.add(key + " (not listed for " + slot + ")");
                continue;
            }
            if (!inv.actionShown("btnDelete")) {
                kept.add(key + " " + inv.badges());
                inv.back();
                continue;
            }
            String msg = inv.delete();
            soft("Are you sure you want to delete this invoice?".equals(msg), "\"Delete Invoice\" message: '" + msg + "'");
            deleted.add(key + " (" + slot + ")");
        }
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("run", run == null ? "" : run);
        rec.put("at", Instant.now().toString());
        rec.put("runLevels", levelsSaid);
        rec.put("deleted", deleted);
        rec.put("kept", kept);
        rec.put("runs", runsMade);
        rec.put("levelsAndViewing", "kept (iOS) — see lastSeed for what they were before");
        record("lastSweep", rec);
        System.out.println(">>> SWEEP run levels: " + levelsSaid + " · deleted " + deleted + " · kept " + kept + " · runs " + runsMade);
        assertSoft();
    }
}
