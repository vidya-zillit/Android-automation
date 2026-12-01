package com.zillit.automation.tests;

import com.zillit.automation.core.DeviceUser;
import com.zillit.automation.core.KitState;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.core.WebSteps;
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

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tools → PURCHASE ORDER, crew and approver — mirrors the iOS kit (ios-e2e/purchase-orders: SEED,
 * IPO-01 … IPO-07) and the web kit's crew cases (zillit_web/e2e/purchase-orders) where Android has
 * the screen. Case plan: android-map-po-invoices.md, C1.
 *
 * <p>Role slots (as on iOS; whoever is logged in on each device is that slot's user):
 * <ul>
 *   <li>user1 — crew raiser: not in Accounts, not a project admin, no PO posting rights. Raises,
 *       edits, drafts and deletes their own POs.</li>
 *   <li>user2 — approver: level 1 of user1's department's Purchase Orders chain (SEED sets it).</li>
 * </ul>
 * No user3: the iOS kit has none.
 *
 * <p>SEED (web, the iOS kit's steps {@code ensureViewing} + {@code setPOLevels}): user1 gets
 * Purchase Order Viewing when missing, and user1's department — read from user1's Create PO form,
 * which Android pre-fills — gets one PO approval level, user2. Both are KEPT, as the iOS kit decides
 * ("the approval level stays"); what they were before is recorded in
 * {@code ~/Downloads/zillit-e2e/android-purchase-orders/kit-state.json → lastSeed}.
 *
 * <p>Data (user decisions, 20–21 Nov): user1's PO 1 ("e2e Android PO 1 &lt;run&gt;", first vendor,
 * one line 2 × 50 Purchase) is raised, rejected, edited, approved and KEPT (iOS). The draft, the
 * template ("e2e Android tpl &lt;run&gt;", created and deleted; no PO is raised from it) and the
 * pending PO 2 are deleted by their own cases; SWEEP deletes any left behind, and also a PO 1 left Rejected by a
 * failed APO-09 (user, 22 Nov: the creator can delete at any status). No file is attached
 * (Android can't remove an upload); no PO from an admin senior accountant ("Accounts Entered");
 * Vendors are another suite's. Writes need ZILLIT_ALLOW_DATA_CHANGES=true; the web steps need
 * ZILLIT_WEB_PROFILE.
 *
 * <p>Not on Android: the Account Hub console (Account Hub → "Available on web only"): Enter PO /
 * Accounts Entered, Process, Post to Ledger, Send to Vendor, Assign / Reassign, Return to Approval,
 * PO Settings and auto-assignment (web PO-03, 04, 40–42, 59, 70–115, 122); Split Line (PO-26); the
 * Assistant View (PO-04). Android shows Approve / Reject with no creator exclusion and Delete to the
 * creator at every status.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PurchaseOrderTest extends RoleSuiteTest {

    /** ios-e2e folder whose web-steps.js the web steps come from. */
    private static final String WEB_KIT = "purchase-orders";
    /** This kit's own state (~/Downloads/zillit-e2e/android-purchase-orders/kit-state.json). */
    private static final String STATE = "android-purchase-orders";

    private Integer run;
    private String dept;
    private String po1;
    private String po2;
    private final List<String> soft = new ArrayList<>();
    private final Set<Phone> opened = ConcurrentHashMap.newKeySet();
    private ScheduledExecutorService keepAlive;

    @Override
    protected List<Slot> slots() {
        return List.of(
                new Slot("user1", "Crew raiser: not Accounts, not admin, no PO posting rights"),
                new Slot("user2", "Approver: level 1 of user1's department's PO chain (SEED sets it on the web)"));
    }

    // ------------------------------------------------------------ plumbing

    /**
     * Appium ends a session after 120 s without a command (DriverFactory newCommandTimeout), and
     * the second device idles that long while the first works or a web step runs: ping every
     * device this suite opened every 40 s (Appium serialises commands per session).
     */
    @BeforeAll
    void startKeepAlive() {
        keepAlive = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "po-keepalive");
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

    /** This run's number (the kit's own counter, taken once). */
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

    private String desc(int n) {
        return "e2e Android PO " + n + " " + run();
    }

    private String line() {
        return "e2e Android line " + run();
    }

    private String draftName() {
        return "e2e Android draft " + run();
    }

    private String templateName() {
        return "e2e Android tpl " + run();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    private static boolean accountantDesignation(String d) {
        String x = d.toLowerCase();
        return x.contains("accountant") || x.contains("financial controller");
    }

    private void record(String key, Object value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(key, value);
        KitState.patch(STATE, m);
    }

    /** Is a Tools row named like one of {@code names} listed for the device's user (no skip)? */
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
        assertTrue(po.isLanding(Duration.ofSeconds(25)), p.slot + ": Purchase Order should open \"PURCHASE ORDERS\" with its tiles. Screen: "
                + po.describeScreen());
        return po;
    }

    private PurchaseOrderPage list(Phone p) {
        PurchaseOrderPage po = landing(p);
        assertTrue(po.openAllPurchaseOrders(), p.slot + ": \"All Purchase Orders\" should open the list. Screen: " + po.describeScreen());
        return po;
    }

    private PurchaseOrderPage tab(Phone p, String tab) {
        PurchaseOrderPage po = list(p);
        boolean open = po.openTab(tab);
        String was = open ? null : p.foreground();
        if (was != null) {
            System.out.println(">>> " + p.slot + ": " + was + " had the screen; back to Zillit");
            po = list(p);
            open = po.openTab(tab);
        }
        assertTrue(open, p.slot + ": the \"" + tab + "\" tab should open. Screen: " + po.describeScreen());
        return po;
    }

    /** user1: My POs → "Create PO" → "CREATE PO" loaded. */
    private PurchaseOrderPage startPO(Phone p) {
        PurchaseOrderPage po = tab(p, "My POs");
        assertTrue(po.tapFab(), "\"Create PO\" should be offered");
        assertTrue(po.isForm(PurchaseOrderPage.TITLE_CREATE, Duration.ofSeconds(45)),
                "\"Create PO\" should open \"CREATE PO\". Screen: " + po.describeScreen());
        return po;
    }

    /** Fills the line (description, qty, price, Purchase) of a fresh form. */
    private void fillLine(PurchaseOrderPage po, String qty, String price) {
        assertTrue(po.setLineDescription(line()), "Line 1's DESCRIPTION (\"Item description\") should take text. Screen: " + po.describeScreen());
        assertTrue(po.setQty(qty), "QTY should take " + qty);
        assertTrue(po.setUnitPrice(price), "UNIT PRICE should take " + price);
        assertTrue(po.pickExpenditure("Purchase"), "EXPENDITURE TYPE → \"Select Expenditure Type\" → Purchase");
    }

    /**
     * Save → {@code item}; when the summary lists "Currency is required" / "Company is required" the
     * empty picker is filled and it's submitted again. Fails with the bullets otherwise.
     */
    private void submit(PurchaseOrderPage po, String item) {
        List<String> before = List.of();
        for (int attempt = 0; attempt < 3; attempt++) {
            assertTrue(po.saveAndChoose(item), "Save → \"" + item + "\" should be offered. Screen: " + po.describeScreen());
            String out = po.waitFormOutcome(Duration.ofSeconds(60), before);
            if ("closed".equals(out)) return;
            if (out.startsWith("errors: ")) {
                before = po.errorBullets();
                boolean fixed = false;
                if (out.contains("Currency is required")) fixed = po.ensureCurrency("GBP");
                if (out.contains("Company is required")) fixed = po.ensureCompany() || fixed;
                if (fixed) continue;
            }
            fail("\"" + item + "\" didn't go through: " + out);
        }
        fail("\"" + item + "\" still refused after filling Currency / Company: " + po.errorBullets());
    }

    /** user1 raises a PO (first vendor, the description, one line 2 × 50 Purchase) and finds it in My POs. */
    private PurchaseOrderPage.Row raise(Phone p, String description) {
        PurchaseOrderPage po = startPO(p);
        String vendor = po.pickFirstVendor();
        assertFalse(vendor.isEmpty(), "The vendor sheet should list a vendor after \"+ Add New Vendor\". Screen: " + po.describeScreen());
        assertTrue(po.setPoDescription(description), "DESCRIPTION should take text");
        fillLine(po, "2", "50");
        submit(po, "Submit");
        assertTrue(po.isList(Duration.ofSeconds(20)), "Submit should return to the list. Screen: " + po.describeScreen());
        assertTrue(po.openTab("My POs"), "My POs should open");
        po.search(description);
        PurchaseOrderPage.Row row = po.rowWith(description, Duration.ofSeconds(20));
        System.out.println(">>> raised (vendor " + vendor + "): " + row);
        assertNotNull(row, "My POs should list \"" + description + "\". Screen: " + po.describeScreen());
        return row;
    }

    private void needPo1() {
        requireDataChanges("needs PO 1, which APO-06 raises");
        assertNotNull(po1, "PO 1 wasn't raised (APO-06)");
    }

    /** user1: My POs → PO 1 opened. */
    private PurchaseOrderPage openPo1(Phone p) {
        PurchaseOrderPage po = tab(p, "My POs");
        po.search(desc(1));
        assertTrue(po.openRow(po1), "My POs should list " + po1 + ". Screen: " + po.describeScreen());
        assertTrue(po.isDetail(Duration.ofSeconds(40)), po1 + " should open \"PURCHASE ORDER\". Screen: " + po.describeScreen());
        return po;
    }

    // ------------------------------------------------------------ SEED

    @Test
    @Order(0)
    @DisplayName("SEED · On the web: user1 gets Purchase Order Viewing; user1's department (from their Create PO form) gets PO level 1 = user2 (kept, as iOS)")
    void seed() {
        requireDataChanges("gives user1 Purchase Order Viewing and sets user1's department's PO approval level on the web");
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
            assertTrue(toolListed(p1, PurchaseOrderPage.TOOL_NAMES), "user1 still has no Purchase Order row after the web gave "
                    + "Viewing: " + viewing);
        }
        PurchaseOrderPage po = startPO(p1);
        dept = po.departmentValue();
        po.backFromForm(true);
        assertFalse(dept.isEmpty(), "Couldn't read " + p1.who().name() + "'s department from the Create PO form (DEPARTMENT is empty)");

        List<WebSteps.Step> steps = new ArrayList<>();
        if (listed) steps.add(WebSteps.step("ensureViewing", crew));
        steps.add(WebSteps.from("./dept-levels.mjs", "setLevelsAs", "purchase_orders", dept, List.of(approver)));
        List<Object> res = web(WEB_KIT, "Viewing + " + dept + " PO level 1 = " + approver.get("name"), steps.toArray(new WebSteps.Step[0]));
        if (listed) viewing = res.get(0);
        Map<String, Object> levels = map(res.get(res.size() - 1));

        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("at", Instant.now().toString());
        rec.put("user1", crew);
        rec.put("user2", approver);
        rec.put("department", dept);
        rec.put("viewing", viewing);
        rec.put("levels", levels);
        rec.put("putBack", "no — kept, as the iOS kit decides (Viewing and the PO level stay)");
        record("lastSeed", rec);
        System.out.println(">>> " + dept + " PO levels " + levels.get("before") + " → " + levels.get("saved") + " · Viewing " + viewing);

        assertTrue(Boolean.TRUE.equals(map(map(viewing).get("after")).get("Viewing")), "user1 has no Viewing on Purchase Order: " + viewing);
        assertTrue(Pattern.compile("(?i)saved successfully|builder closed").matcher(String.valueOf(levels.get("saved"))).find(),
                "The PO levels weren't saved: " + levels.get("saved"));
        seeded = true;
    }

    // ------------------------------------------------------------ read-only

    @Test
    @Order(1)
    @DisplayName("APO-00 · The connected users: user1 (crew raiser) and user2 (approver) are different people; user1 isn't a project admin or an accountant")
    void users() {
        // user1's own checks first: they need only user1's phone (a missing user2 phone must not hide them).
        DeviceUser u1 = dev("user1").who();
        System.out.println(">>> user1 = " + u1);
        requireRole(!u1.admin(), "user1 (" + u1.name() + ") is a project admin — Android moves admins to \"All POs\"; connect a crew login as user1");
        requireRole(!accountantDesignation(u1.designation()), "user1 (" + u1.name() + ", " + u1.designation()
                + ") looks like an accountant — user1 must be crew (not in Accounts)");
        DeviceUser u2 = dev("user2").who();
        System.out.println(">>> user2 = " + u2);
    }

    @Test
    @Order(2)
    @DisplayName("APO-01 · Entry (user1): \"PURCHASE ORDERS\" (All Purchase Orders / Vendors / Invoices); tabs Approval Queue, My POs, My Dept, PO Drafts (no All POs); \"Create PO\", \"Search POs…\"; Filters off the Approval Queue only")
    void entry() {
        Phone p = dev("user1");
        PurchaseOrderPage po = landing(p);
        for (String[] tile : PurchaseOrderPage.TILES) {
            assertTrue(po.hasText(tile[0]) && po.hasText(tile[1]), "Tile \"" + tile[0] + "\" / \"" + tile[1] + "\". Screen: " + po.describeScreen());
        }
        assertTrue(po.openAllPurchaseOrders(), "\"All Purchase Orders\" should open the list");
        assertTrue(PurchaseOrderPage.TITLE_LIST.equalsIgnoreCase(po.toolbarTitle()), "List title \"PURCHASE ORDERS\": " + po.toolbarTitle());
        String[][] tabs = {{"Approval Queue", "Approval Queue ("}, {"My POs", "My POs ("}, {"My Dept", "My Dept ("}, {"PO Drafts", "PO Drafts ("}};
        for (String[] t : tabs) {
            assertTrue(po.tabLabel(t[0]).startsWith(t[1]), "Tab \"" + t[1] + "n)\" expected, got '" + po.tabLabel(t[0]) + "'");
        }
        assertFalse(po.tabShown("All POs"), "A crew user has no \"All POs\" tab (it's for admins / PO posting rights)");
        assertTrue("Create PO".equalsIgnoreCase(po.fabText()), "FAB \"Create PO\": '" + po.fabText() + "'");
        assertEquals("Search POs…", po.searchHint(), "Search hint");
        assertFalse(po.filterShown(), "The list opens on Approval Queue, which has no Filter");

        assertTrue(po.openTab("My POs"), "My POs should open");
        assertTrue(po.filterShown(), "My POs has \"Filter\"");
        assertTrue(po.openFilters(), "Filter should open \"Filters\" / \"Refine your POs\"");
        for (String t : new String[]{"Filters", "STATUS", "All", "Pending", "Approved", "Rejected", "Sort By", "Date: Newest First", "Apply Filters", "Reset"}) {
            assertTrue(po.hasText(t, Duration.ofSeconds(2)) || po.scrollToText(t), "The Filters sheet shows \"" + t + "\". Screen: " + po.describeScreen());
        }
        po.resetFilters();
        po.back();

        assertTrue(po.openTab("PO Drafts"), "PO Drafts should open");
        assertFalse(po.filterShown(), "PO Drafts has no Filter");
        assertTrue(po.hasText("Drafts") || po.hasTextMatching("(?i)drafts", Duration.ofSeconds(2)), "Sub-tab \"Drafts\"");
        assertEquals("Search drafts…", po.searchHint(), "Drafts search hint");
        assertTrue(po.openDraftsSub("Templates"), "Sub-tab \"Templates\"");
        assertTrue("Create Template".equalsIgnoreCase(po.fabText()), "On Templates the FAB reads \"Create Template\": '" + po.fabText() + "'");
        assertEquals("Search templates…", po.searchHint(), "Templates search hint");
        System.out.println(">>> tabs: " + po.tabLabel("Approval Queue") + " | " + po.tabLabel("My POs") + " | "
                + po.tabLabel("My Dept") + " | " + po.tabLabel("PO Drafts"));
        screenshot("po-entry");
    }

    @Test
    @Order(3)
    @DisplayName("APO-02 · Account Hub (user1) is web-only: \"Available on web only\" / \"Account Hub is currently not available on mobile devices. …\" → OK")
    void accountHubWebOnly() {
        // The Account Hub row shows only with its viewing access, which the web grid has no column for (iOS IAH-01): the
        // dialog is checked on whichever connected user has the row (24 Nov: user1 is a new login without it).
        java.util.List<String> seenRows = new java.util.ArrayList<>();
        Phone p = phoneWithToolRow("Account Hub", seenRows, "user1", "user2");
        assertNotNull(p, "Neither connected user has the Tools row \"Account Hub\" (no web grid column can give it): " + String.join(" · ", seenRows));
        openTool(p, "Account Hub");
        PurchaseOrderPage po = new PurchaseOrderPage(p.driver);
        assertTrue(po.hasText("Available on web only", Duration.ofSeconds(8)), p.slot + ": Account Hub should say \"Available on web only\". Screen: "
                + po.describeScreen());
        assertEquals("Account Hub is currently not available on mobile devices. Please log in via the web to access this tool.",
                po.dialogMessage(), "The web-only message");
        po.tapDialogButton("OK");
    }

    @Test
    @Order(4)
    @DisplayName("APO-03 · Form checks (user1, dry): \"CREATE PO\", DEPARTMENT pre-filled, no EFFECTIVE DATE; Submit empty → \"Please fix the errors below:\" bullets; a vendor clears its bullet; Back → \"Discard changes?\"; nothing raised")
    void emptySubmit() {
        Phone p = dev("user1");
        PurchaseOrderPage po = startPO(p);
        String check = "e2e Android check " + run();
        String department = po.departmentValue();
        System.out.println(">>> DEPARTMENT pre-filled: '" + department + "'");
        assertFalse(department.isEmpty(), "DEPARTMENT should be pre-filled with user1's own department");
        String address = po.vendorAddress();
        soft(address.isEmpty() || "Select a vendor first".equals(address), "VENDOR ADDRESS reads \"Select a vendor first\" before a vendor: '" + address + "'");
        po.scrollToTop();
        soft(!po.labelShown("EFFECTIVE DATE"), "A crew user's form has no EFFECTIVE DATE");

        assertTrue(po.tapSave(), "Save should be offered");
        List<String> items = po.chooserItems(Duration.ofSeconds(5));
        assertEquals(List.of("Submit", "Save as Draft", "Create Template"), items, "The \"Save\" chooser of a new PO");
        assertTrue(po.choose("Submit"), "\"Submit\"");
        assertTrue(po.errorsShown(Duration.ofSeconds(10)), "Submit with nothing filled should show \"Please fix the errors below:\". Screen: "
                + po.describeScreen());
        List<String> bullets = po.errorBullets();
        System.out.println(">>> empty submit: " + bullets);
        for (String b : new String[]{"• Vendor is required", "• At least one line item is required", "• Line item description is required",
                "• Expenditure type is required"}) {
            assertTrue(bullets.contains(b), "Expected \"" + b + "\" in " + bullets);
        }

        String vendor = po.pickFirstVendor();
        assertFalse(vendor.isEmpty(), "The vendor sheet should list a vendor");
        assertTrue(po.setPoDescription(check), "DESCRIPTION should take text");
        po.saveAndChoose("Submit");
        String out = po.waitFormOutcome(Duration.ofSeconds(20), bullets);
        List<String> after = po.errorBullets();
        System.out.println(">>> with a vendor: " + after);
        assertTrue(out.startsWith("errors"), "With the lines still empty, Submit must stay on the form: " + out);
        assertFalse(after.contains("• Vendor is required"), "Picking a vendor should clear its bullet (PO-33): " + after);
        assertTrue(after.contains("• Line item description is required"), "The line bullets stay: " + after);

        assertTrue(po.backFromForm(false), "Back with edits should ask \"Discard changes?\"");
        assertTrue(po.waitToolbarTitle(PurchaseOrderPage.TITLE_CREATE, Duration.ofSeconds(5)), "\"Keep editing\" stays on the form");
        assertTrue(po.backFromForm(true), "Back again should ask \"Discard changes?\"");
        assertTrue(po.isList(Duration.ofSeconds(15)), "\"Discard\" returns to the list. Screen: " + po.describeScreen());
        assertTrue(po.openTab("My POs"), "My POs should open");
        po.search(check);
        assertTrue(po.rowGone(check, Duration.ofSeconds(4)), "Nothing was raised: " + po.rows());
        po.clearSearch();
        assertSoft();
    }

    @Test
    @Order(5)
    @DisplayName("APO-04 · Line, tax and delivery checks (user1, dry): qty 0, price 0, \"+ Add Line Item\" / \"✕\", Other tax 101%, Rent FROM / TO, a too-large total, delivery email / phone — then Discard")
    void lineChecks() {
        Phone p = dev("user1");
        PurchaseOrderPage po = startPO(p);
        // No vendor is picked: "Vendor is required" keeps every Submit here a dry run.
        assertTrue(po.setQty("0") && po.setUnitPrice("0"), "QTY / UNIT PRICE should take 0");
        po.saveAndChoose("Submit");
        assertTrue(po.errorsShown(Duration.ofSeconds(10)), "Submit should list errors");
        List<String> b1 = po.errorBullets();
        System.out.println(">>> qty 0 / price 0: " + b1);
        assertTrue(b1.contains("• Vendor is required"), "No vendor → \"• Vendor is required\" (keeps it dry): " + b1);
        assertTrue(b1.contains("• Quantity must be greater than 0"), "Qty 0 → \"• Quantity must be greater than 0\": " + b1);
        assertFalse(b1.stream().anyMatch(s -> s.contains("Unit price")), "Price 0 passes (no unit price bullet): " + b1);

        assertTrue(po.addLineItem(), "\"+ Add Line Item\" should add a line");
        assertTrue(po.lineShown(2), "\"Line 2\" should appear");
        assertTrue(po.lineHasRemove(1) && po.lineHasRemove(2), "With two lines each has \"✕\"");
        assertTrue(po.removeLine(2), "\"✕\" on Line 2 removes it");
        assertFalse(po.lineShown(2), "Line 2 is gone");
        assertFalse(po.lineHasRemove(1), "A single line has no \"✕\"");

        assertTrue(po.pickTaxOther(), "TAX → \"Select Tax Type\" → \"Other (enter custom rate)\"");
        assertTrue(po.setTaxRate("101"), "TAX RATE becomes editable for Other");
        po.saveAndChoose("Submit");
        String out = po.waitFormOutcome(Duration.ofSeconds(20), b1);
        List<String> b2 = po.errorBullets();
        System.out.println(">>> tax 101: " + b2 + " (" + out + ")");
        assertTrue(b2.contains("• Tax rate must be between 0% and 100%"), "Tax 101% → \"• Tax rate must be between 0% and 100%\": " + b2);

        assertTrue(po.pickExpenditure("Rent"), "EXPENDITURE TYPE → Rent");
        assertTrue(po.rentDatesShown(), "Rent adds \"FROM\" / \"TO\"");
        assertTrue(po.setTaxRate("20"), "TAX RATE back to 20");
        assertTrue(po.setQty("9999999999") && po.setUnitPrice("9999999"), "A huge qty × price");
        boolean email = po.setDeliveryEmail("x");
        boolean phone = po.setDeliveryPhone("123");
        System.out.println(">>> delivery email field: " + email + " · phone field: " + phone);
        po.saveAndChoose("Submit");
        out = po.waitFormOutcome(Duration.ofSeconds(20), b2);
        List<String> b3 = po.errorBullets();
        System.out.println(">>> huge total / delivery: " + b3 + " (" + out + ")");
        assertTrue(b3.contains("• Total is too large. Please reduce the quantity or unit price."), "A total over 9,007,199,254,740,991 → "
                + "\"• Total is too large. Please reduce the quantity or unit price.\": " + b3);
        assertFalse(b3.contains("• Tax rate must be between 0% and 100%"), "20% clears the tax bullet: " + b3);
        if (email) soft(b3.contains("• Please enter a valid email address"), "Delivery email \"x\" → \"• Please enter a valid email address\": " + b3);
        else System.out.println(">>> the PO form template has no delivery email field — not checked");
        if (phone) soft(b3.contains("• Phone number must have at least 5 digits"), "Phone \"123\" → \"• Phone number must have at least 5 digits\": " + b3);
        else System.out.println(">>> the PO form template has no delivery phone field — not checked");

        assertTrue(po.backFromForm(true), "Back should ask \"Discard changes?\" → Discard");
        assertTrue(po.isList(Duration.ofSeconds(15)), "Discard returns to the list");
        assertSoft();
    }

    @Test
    @Order(6)
    @DisplayName("APO-05 · Pickers (user1, dry): \"Vendors\" sheet (\"+ Add New Vendor\", a search that offers to add it), vendor address, \"+ Create Vendor\" → Cancel, \"Select Account Code\" offers Use \"e2e999\" — then Discard")
    void pickers() {
        Phone p = dev("user1");
        PurchaseOrderPage po = startPO(p);
        assertTrue(po.openVendorPicker(), "VENDOR should open the \"Vendors\" sheet");
        List<String> rows = po.pickerLabels();
        System.out.println(">>> vendor sheet: " + rows.subList(0, Math.min(rows.size(), 6)));
        assertTrue(!rows.isEmpty() && "+ Add New Vendor".equals(rows.get(0)), "The first row is \"+ Add New Vendor\": " + rows);
        String none = "zz e2e none " + run();
        po.pickerSearch(none);
        assertTrue(po.pickerLabels().contains("+ Add New Vendor “" + none + "”"), "A search with no vendor offers \"+ Add New Vendor “"
                + none + "”\" (not tapped): " + po.pickerLabels());
        po.closeSheet();

        String vendor = po.pickFirstVendor();
        assertFalse(vendor.isEmpty(), "A vendor should be picked");
        String address = po.vendorAddress();
        System.out.println(">>> " + vendor + " → address '" + address + "'");
        soft(address.isEmpty() || !"Select a vendor first".equals(address), "VENDOR ADDRESS shows the address or \"No address on file\": '" + address + "'");

        assertTrue(po.tapCreateVendorLink(), "\"+ Create Vendor\" under the vendor field");
        assertTrue(po.waitToolbarTitle("CREATE VENDOR", Duration.ofSeconds(15)), "It opens \"CREATE VENDOR\". Screen: " + po.describeScreen());
        assertTrue(po.tapId("btnCancel"), "Create Vendor's \"Cancel\"");
        assertTrue(po.waitToolbarTitle(PurchaseOrderPage.TITLE_CREATE, Duration.ofSeconds(10)), "Cancel returns to \"CREATE PO\" (nothing created)");

        assertTrue(po.openNominalPicker(), "NOMINAL CODE / ACCOUNT CODE should open \"Select Account Code\"");
        po.pickerSearch("e2e999");
        assertTrue(po.pickerLabels().contains("Use \"e2e999\""), "An unknown code offers Use \"e2e999\": " + po.pickerLabels());
        assertTrue(po.pickerSubtitles().contains("New code — not in Chart of Accounts"), "… \"New code — not in Chart of Accounts\": " + po.pickerSubtitles());
        po.closeSheet();

        assertTrue(po.backFromForm(true), "Back should ask \"Discard changes?\" → Discard");
        assertTrue(po.isList(Duration.ofSeconds(15)), "Discard returns to the list");
        assertSoft();
    }

    // ------------------------------------------------------------ raise → reject → edit → approve

    @Test
    @Order(10)
    @DisplayName("APO-06 · user1 raises PO 1 (first vendor, 2 × 50 Purchase) → Submit: My POs reads \"Pending (0/1)\", £100.00; user2's open Approval Queue lists it live")
    void raisePo1() {
        requireDataChanges("raises PO 1 (kept, as iOS)");
        Phone p2 = dev("user2");
        PurchaseOrderPage queue = tab(p2, "Approval Queue");
        String pillBefore = queue.tabLabel("Approval Queue");
        Phone p1 = dev("user1");
        PurchaseOrderPage.Row row = raise(p1, desc(1));
        po1 = row.number();
        record("po1", Map.of("run", run(), "number", po1, "description", desc(1), "kept", "yes (iOS)"));
        assertFalse(po1.isEmpty() || "Draft".equals(po1), "PO 1 should get a PO number: " + row);
        assertTrue(row.status().startsWith("Pending"), "Its status reads \"Pending (0/1)\": " + row);
        soft("Pending (0/1)".equals(row.status()), "One level → \"Pending (0/1)\": '" + row.status() + "'");
        soft(row.amount().endsWith("100.00"), "Amount 2 × 50 = 100.00: '" + row.amount() + "'");

        PurchaseOrderPage.Row live = queue.rowWith(po1, Duration.ofSeconds(25));
        PurchaseOrderPage.Row listed = live;
        if (live == null) {
            queue.openTab("Approval Queue");
            listed = queue.rowWith(po1, Duration.ofSeconds(8));
        }
        System.out.println(">>> user2's queue: " + (live != null ? "live " + live : listed != null ? "after reopening " + listed : "NOT listed")
                + " · tab '" + pillBefore + "' → '" + queue.tabLabel("Approval Queue") + "'");
        requireRole(listed != null, p2.who().name() + " doesn't get " + po1 + " in the Approval Queue — user2 must be level 1 of " + dept + "'s PO chain");
        soft(live != null, po1 + " reached user2's open Approval Queue only after reopening it (not live)");
        assertSoft();
    }

    @Test
    @Order(11)
    @DisplayName("APO-07 · Search My POs (user1): \"  e2e Android PO 1 <run>  \" (spaces around) and the PO number both find PO 1")
    void searchMyPos() {
        needPo1();
        PurchaseOrderPage po = tab(dev("user1"), "My POs");
        po.search("  " + desc(1) + "  ");
        assertNotNull(po.rowWith(po1, Duration.ofSeconds(8)), "The search with spaces around should find " + po1 + ": " + po.rows());
        po.search(po1);
        assertNotNull(po.rowWith(po1, Duration.ofSeconds(8)), "The PO number should find " + po1 + ": " + po.rows());
        po.clearSearch();
    }

    @Test
    @Order(12)
    @DisplayName("APO-08 · user2 rejects PO 1 (Approve / Reject, no Edit / Delete / Query): \"Reject PO\" stays open on a blank reason; user1 reads Rejected, REJECTED BY user2 and the REASON")
    void rejectPo1() {
        needPo1();
        String reason = "e2e Android reject " + run();
        Phone p2 = dev("user2");
        PurchaseOrderPage a = tab(p2, "Approval Queue");
        boolean listed = a.rowWith(po1, Duration.ofSeconds(15)) != null;
        requireRole(listed, po1 + " isn't in " + p2.who().name() + "'s Approval Queue");
        assertTrue(a.openRow(po1) && a.isDetail(Duration.ofSeconds(40)), "user2 should open " + po1 + ". Screen: " + a.describeScreen());
        List<String> actions = a.shownActions();
        System.out.println(">>> user2's actions on " + po1 + ": " + actions);
        requireRole(actions.contains("btnApprove") && actions.contains("btnReject"), "user2 should have Approve / Reject on " + po1 + " (level 1 of " + dept + ")");
        assertFalse(actions.contains("btnEdit") || actions.contains("btnDelete"), "Not the creator: no Edit / Delete (PO-123): " + actions);
        // 24 Nov build: the approver's PO page also offers "Query" (raise a query to the creator), as the web's approver can.
        System.out.println(">>> opened from the Approval Queue, Query " + (actions.contains("btnQuery") ? "offered" : "not offered"));

        assertTrue(a.openReject(), "Reject should open \"Reject PO\" with a reason box");
        a.tapPositive();
        assertTrue(a.hasText("Reject PO", Duration.ofSeconds(2)) && a.dialogInput() != null,
                "\"Reject PO\" with no reason must stay open (\"Please enter a reason for rejection\")");
        assertTrue(a.typeDialogInput("Enter rejection reason…", reason), "The reason box should take text");
        a.tapPositive();
        assertTrue(a.leftDetail(Duration.ofSeconds(40)), "Reject closes the detail (no toast). Screen: " + a.describeScreen());

        Phone p1 = dev("user1");
        PurchaseOrderPage c = tab(p1, "My POs");
        c.search(desc(1));
        PurchaseOrderPage.Row row = c.rowWith(po1, Duration.ofSeconds(20));
        assertNotNull(row, "My POs should list " + po1);
        assertEquals("Rejected", row.status(), "user1's row: " + row);
        assertTrue(c.openRow(po1) && c.isDetail(Duration.ofSeconds(40)), "user1 should open " + po1);
        assertTrue(c.rejectionCardShown(), "The \"Rejection\" card should show");
        String by = c.infoValue("rowRejectedBy");
        String said = c.infoValue("rowRejectionReason");
        System.out.println(">>> REJECTED BY '" + by + "' REASON '" + said + "'");
        assertEquals(reason, said, "REASON");
        soft(by.contains(p2.who().name()), "REJECTED BY names user2 (" + p2.who().name() + "): '" + by + "'");
        assertSoft();
    }

    @Test
    @Order(13)
    @DisplayName("APO-09 · user1 edits the rejected PO 1 → Save (no chooser): Pending again; user2 approves (no confirm): Approved, \"✓ user2\" in the Approval Chain, no Edit; History lists it")
    void editAndApprove() {
        needPo1();
        Phone p1 = dev("user1");
        PurchaseOrderPage c = openPo1(p1);
        assertTrue(c.actionShown("btnEdit"), "The creator has \"Edit\" on a rejected PO. Actions: " + c.shownActions());
        assertTrue(c.openEdit(), "Edit should open \"EDIT PO\". Screen: " + c.describeScreen());
        // "EDIT PO" opens on the defaults and fills the PO in when it has loaded (24 Nov: DESCRIPTION, company and account
        // code were still empty when the edit began): wait for the PO's description first.
        assertTrue(c.fieldHolds(desc(1), Duration.ofSeconds(25)), "FINDING: \"EDIT PO\" doesn't fill in the PO: its DESCRIPTION box"
                + " stays on \"Enter description\" (the PO was raised with \"" + desc(1) + "\"), waited 25 s. Screen: " + c.describeScreen());
        // 24 Nov r9 + r10: the box held the description, then a moment later read "Enter description" again (company and
        // nominal code on their placeholders too) and the edit had nothing to change. Look again after 6 s before editing.
        try {
            Thread.sleep(6000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        assertTrue(c.fieldHolds(desc(1), Duration.ofSeconds(4)), "FINDING: \"EDIT PO\" showed the PO's DESCRIPTION \"" + desc(1)
                + "\", then cleared it a few seconds later (the form went back to empty defaults). Screen: " + c.describeScreen());
        // 24 Nov r9 / r10 / r11: the box held the description (also 6 s in, r11), then the edit found it gone and the form read
        // "Enter description", "Select company", "Select account code": EDIT PO resets the PO's header fields some seconds in.
        assertTrue(c.replaceField(desc(1), desc(1) + " edited"), "FINDING: \"EDIT PO\" showed the PO's DESCRIPTION \"" + desc(1)
                + "\", then cleared it before it could be edited (the form went back to \"Enter description\", company and nominal"
                + " code empty). Screen: " + c.describeScreen());
        assertTrue(c.tapSave(), "Save");
        List<String> chooser = c.chooserItems(Duration.ofSeconds(3));
        soft(chooser.isEmpty(), "Edit PO's Save runs at once (single option), but a chooser came: " + chooser);
        if (!chooser.isEmpty()) c.choose(chooser.get(0));
        String out = c.waitFormOutcome(Duration.ofSeconds(60), List.of());
        assertEquals("closed", out, "Save on \"EDIT PO\" should update it (\"PO updated\")");
        if (c.isDetail(Duration.ofSeconds(20))) {
            System.out.println(">>> after the update: " + c.detailStatus());
            soft(c.detailStatus().startsWith("Pending"), "Updated PO reads Pending again: '" + c.detailStatus() + "'");
            soft(!c.rejectionCardShown(), "The Rejection card is gone after re-submitting");
        }

        Phone p2 = dev("user2");
        PurchaseOrderPage a = tab(p2, "Approval Queue");
        assertNotNull(a.rowWith(po1, Duration.ofSeconds(20)), po1 + " should be back in user2's Approval Queue. Screen: " + a.describeScreen());
        assertTrue(a.openRow(po1) && a.isDetail(Duration.ofSeconds(40)), "user2 should open " + po1);
        assertTrue(a.approve(), "Approve (no confirmation) should close the detail. Screen: " + a.describeScreen());
        soft(a.rowGone(po1, Duration.ofSeconds(15)), po1 + " should leave user2's Approval Queue");

        PurchaseOrderPage d = tab(p1, "My POs");
        d.search(desc(1));
        PurchaseOrderPage.Row row = d.rowWith(po1, Duration.ofSeconds(20));
        assertNotNull(row, "My POs should list " + po1);
        assertEquals("Approved", row.status(), "user1's row after the approval: " + row);
        assertTrue(d.openRow(po1) && d.isDetail(Duration.ofSeconds(40)), "user1 should open " + po1);
        List<String> chain = d.approvalChain();
        List<String> actions = d.shownActions();
        System.out.println(">>> chain " + chain + " · actions " + actions);
        soft(chain.stream().anyMatch(t -> t.contains("✓")), "The Approval Chain shows a \"✓\" chip: " + chain);
        soft(chain.stream().anyMatch(t -> t.contains(p2.who().name())), "… naming user2 (" + p2.who().name() + "): " + chain);
        soft(!actions.contains("btnEdit"), "No Edit on an approved PO (unless the project allows amending after approval): " + actions);
        soft(actions.contains("btnDelete"), "Android keeps Delete for the creator at every status: " + actions);
        assertTrue(d.openHistory(), "History should open its sheet");
        String sub = d.historySubtitle();
        List<String> lines = d.historyLines();
        System.out.println(">>> history " + sub + ": " + lines);
        soft(sub.startsWith("PO #") && sub.contains(po1.replaceAll("\\D+", "")), "History subtitle \"PO #…\" for " + po1 + ": '" + sub + "'");
        soft(lines.stream().anyMatch(t -> t.startsWith("by ")), "History lists entries \"by …\": " + lines);
        d.closeHistory();
        assertSoft();
    }

    // ------------------------------------------------------------ drafts, templates, delete

    @Test
    @Order(20)
    @DisplayName("APO-10 · Save as Draft (user1): PO Drafts → Drafts lists it (\"Draft\"); it resumes in \"CREATE PO\" (Update Draft / Create PO / Create Template); its trash → \"Delete Draft\" removes it")
    void draft() {
        requireDataChanges("saves a draft and deletes it");
        Phone p = dev("user1");
        PurchaseOrderPage po = startPO(p);
        assertTrue(po.setPoDescription(draftName()), "DESCRIPTION should take text");
        assertTrue(po.tapSave(), "Save");
        assertEquals(List.of("Submit", "Save as Draft", "Create Template"), po.chooserItems(Duration.ofSeconds(5)), "The \"Save\" chooser");
        assertTrue(po.choose("Save as Draft"), "\"Save as Draft\"");
        assertEquals("closed", po.waitFormOutcome(Duration.ofSeconds(40), List.of()), "Save as Draft should close the form (\"Draft saved\")");
        record("draft", Map.of("run", run(), "description", draftName()));

        assertTrue(po.openTab("PO Drafts") && po.openDraftsSub("Drafts"), "PO Drafts → Drafts");
        po.search(draftName());
        PurchaseOrderPage.Row row = po.rowWith(draftName(), Duration.ofSeconds(15));
        assertNotNull(row, "Drafts should list \"" + draftName() + "\". Screen: " + po.describeScreen());
        assertEquals("Draft", row.status(), "The draft row's status: " + row);

        assertTrue(po.openRow(draftName()), "The draft row should open");
        assertTrue(po.isForm(PurchaseOrderPage.TITLE_CREATE, Duration.ofSeconds(40)), "A draft resumes in \"CREATE PO\". Screen: " + po.describeScreen());
        assertTrue(po.fieldWithText(draftName()), "The description is kept");
        assertTrue(po.tapSave(), "Save");
        assertEquals(List.of("Update Draft", "Create PO", "Create Template"), po.chooserItems(Duration.ofSeconds(5)), "A resumed draft's chooser");
        po.tapDialogButton("Cancel");
        po.backFromForm(true);
        assertTrue(po.isList(Duration.ofSeconds(15)), "Back on the list");

        assertTrue(po.openTab("PO Drafts") && po.openDraftsSub("Drafts"), "PO Drafts → Drafts");
        po.search(draftName());
        assertTrue(po.tapDraftTrash(draftName()), "The draft row's trash (\"Delete draft\")");
        assertTrue(po.hasText("Delete Draft", Duration.ofSeconds(5)), "\"Delete Draft\" should ask");
        String msg = po.dialogMessage();
        assertTrue(msg.startsWith("Are you sure you want to delete the draft \"") && msg.endsWith("This action cannot be undone."),
                "The Delete Draft message: '" + msg + "'");
        po.tapDialogButton("Delete");
        assertTrue(po.rowGone(draftName(), Duration.ofSeconds(15)), "The draft should be gone: " + po.rows());
        record("draft", Map.of("run", run(), "description", draftName(), "deleted", true));
    }

    @Test
    @Order(21)
    @DisplayName("APO-11 · Templates (user1): \"Create Template\" → \"CREATE TEMPLATE\" → \"Save as Template\" refuses a blank name; \"e2e Android tpl <run>\" is listed (Template / Edit / Delete) → \"Delete Template\" removes it")
    void template() {
        requireDataChanges("creates a template and deletes it (no PO is raised from it)");
        Phone p = dev("user1");
        PurchaseOrderPage po = tab(p, "PO Drafts");
        assertTrue(po.openDraftsSub("Templates"), "PO Drafts → Templates");
        assertTrue("Create Template".equalsIgnoreCase(po.fabText()), "FAB \"Create Template\": '" + po.fabText() + "'");
        assertTrue(po.tapFab(), "\"Create Template\"");
        assertTrue(po.isForm(PurchaseOrderPage.TITLE_CREATE_TEMPLATE, Duration.ofSeconds(45)), "\"CREATE TEMPLATE\" should open. Screen: " + po.describeScreen());
        assertTrue(po.setPoDescription(templateName()), "DESCRIPTION should take text");
        fillLine(po, "1", "10");

        assertTrue(po.tapSave(), "Save");
        assertTrue(po.hasText("Save as Template", Duration.ofSeconds(6)), "Save on a new template asks \"Save as Template\" directly. Screen: " + po.describeScreen());
        assertEquals("Enter a name for this template:", po.dialogMessage(), "The name dialog's message");
        po.tapPositive();
        assertTrue(po.waitToolbarTitle(PurchaseOrderPage.TITLE_CREATE_TEMPLATE, Duration.ofSeconds(6)),
                "A blank name is refused (toast \"Template name is required\") and the form stays");

        assertTrue(po.tapSave() && po.hasText("Save as Template", Duration.ofSeconds(6)), "Save asks again");
        assertTrue(po.typeDialogInput("Template name", templateName()), "The \"Template name\" box should take text");
        po.tapPositive();
        assertEquals("closed", po.waitFormOutcome(Duration.ofSeconds(40), List.of()), "Saving the named template should close the form (\"Template saved\")");
        record("template", Map.of("run", run(), "name", templateName()));

        assertTrue(po.openTab("PO Drafts") && po.openDraftsSub("Templates"), "PO Drafts → Templates");
        po.search(templateName());
        assertTrue(po.templateListed(templateName(), Duration.ofSeconds(15)), "Templates should list \"" + templateName() + "\": " + po.templateNames());
        List<String> pills = po.templateRowTexts(templateName());
        System.out.println(">>> template row: " + pills);
        soft("Template".equals(pills.get(0)), "Chip \"Template\": " + pills);
        soft("Edit".equalsIgnoreCase(pills.get(1)) && "Delete".equalsIgnoreCase(pills.get(2)), "Pills \"Edit\" / \"Delete\": " + pills);
        assertTrue(po.tapTemplateDelete(templateName()), "The template's \"Delete\"");
        assertTrue(po.hasText("Delete Template", Duration.ofSeconds(5)), "\"Delete Template\" should ask");
        assertEquals("Are you sure you want to delete the template \"" + templateName() + "\"? This action cannot be undone.",
                po.dialogMessage(), "The Delete Template message");
        po.tapDialogButton("Delete");
        long deadline = System.currentTimeMillis() + 15_000;
        while (po.templateListed(templateName(), Duration.ZERO) && System.currentTimeMillis() < deadline) po.waitNoSpinner(Duration.ofSeconds(2));
        assertFalse(po.templateListed(templateName(), Duration.ZERO), "The template should be gone");
        record("template", Map.of("run", run(), "name", templateName(), "deleted", true));
        assertSoft();
    }

    @Test
    @Order(22)
    @DisplayName("APO-12 · user1 deletes their own pending PO 2 (\"Delete PO?\" … \"This action cannot be undone.\"): it leaves My POs and, live, user2's Approval Queue")
    void deletePendingPo() {
        requireDataChanges("raises PO 2 and deletes it");
        Phone p2 = dev("user2");
        PurchaseOrderPage a = tab(p2, "Approval Queue");
        Phone p1 = dev("user1");
        PurchaseOrderPage.Row row = raise(p1, desc(2));
        po2 = row.number();
        record("po2", Map.of("run", run(), "number", po2, "description", desc(2)));
        assertFalse(po2.isEmpty(), "PO 2 should get a number: " + row);
        PurchaseOrderPage.Row queued = a.rowWith(po2, Duration.ofSeconds(25));
        if (queued == null) {
            a.openTab("Approval Queue");
            queued = a.rowWith(po2, Duration.ofSeconds(8));
        }
        soft(queued != null, po2 + " should reach user2's Approval Queue before it's deleted");

        PurchaseOrderPage c = new PurchaseOrderPage(p1.driver);
        assertTrue(c.openRow(po2) && c.isDetail(Duration.ofSeconds(40)), "user1 should open " + po2);
        String msg = c.openDelete();
        assertEquals("Are you sure you want to delete " + po2 + "? This action cannot be undone.", msg, "The \"Delete PO?\" message");
        c.tapDialogButton("Delete");
        assertTrue(c.leftDetail(Duration.ofSeconds(30)), "Delete closes the detail (no toast)");
        assertTrue(c.openTab("My POs"), "My POs");
        c.search(desc(2));
        assertTrue(c.rowGone(po2, Duration.ofSeconds(15)), po2 + " should leave My POs: " + c.rows());
        record("po2", Map.of("run", run(), "number", po2, "description", desc(2), "deleted", true));

        boolean goneLive = a.rowGone(po2, Duration.ofSeconds(20));
        if (!goneLive) {
            a.openTab("Approval Queue");
            assertTrue(a.rowGone(po2, Duration.ofSeconds(8)), po2 + " is still in user2's Approval Queue after reopening it");
        }
        soft(goneLive, po2 + " left user2's open Approval Queue only after reopening it (not live)");
        assertSoft();
    }

    @Test
    @Order(23)
    @DisplayName("APO-13 · No accountant actions on Android (user1, approved PO 1): only Edit / Delete / View PDF / History / Query; no Send to Vendor, Process, Post, Return to Approval, Assign")
    void noAccountantActions() {
        needPo1();
        PurchaseOrderPage d = openPo1(dev("user1"));
        List<String> actions = d.shownActions();
        List<String> texts = d.screenTextsScrolled(8);
        System.out.println(">>> " + po1 + " actions " + actions);
        assertTrue(actions.contains("btnViewPdf") && actions.contains("btnHistory"), "View PDF and History are always offered: " + actions);
        for (String t : new String[]{"Send to Vendor", "Process", "Post to Ledger", "Post", "Return to Approval", "Return to approval",
                "Assign", "Reassign", "Assign/Reassign", "Close PO"}) {
            assertFalse(texts.contains(t), "\"" + t + "\" isn't on Android (Account Hub console only), found on " + po1);
        }
    }

    // ------------------------------------------------------------ SWEEP

    @Test
    @Order(99)
    @DisplayName("SWEEP · Deletes what this run left: its pending and rejected POs, drafts and template (PO 1 stays once approved, as iOS); Viewing and the PO level stay (iOS), as recorded")
    void sweep() {
        requireDataChanges("deletes this run's leftover pending / rejected POs, drafts and template");
        Phone p = dev("user1");
        List<String> done = new ArrayList<>();
        List<String> kept = new ArrayList<>();
        PurchaseOrderPage po = tab(p, "My POs");
        for (String d : new String[]{desc(1), desc(2)}) {
            Pattern mine = Pattern.compile("^" + Pattern.quote(d) + "( .*)?$");
            for (int i = 0; i < 4; i++) {
                po.search(d);
                PurchaseOrderPage.Row r = po.rows().stream().filter(x -> mine.matcher(x.description()).matches()).findFirst().orElse(null);
                if (r == null) break;
                // User, 22 Nov: the run's own pending AND rejected POs go (the creator can delete at any status); an approved PO 1 stays (iOS).
                if (!r.status().startsWith("Pending") && !"Rejected".equals(r.status())) {
                    kept.add(r.text());
                    break;
                }
                if (!po.openRow(r.number()) || !po.isDetail(Duration.ofSeconds(40))) break;
                String msg = po.openDelete();
                if (msg.isEmpty()) {
                    po.toolbarBack();
                    break;
                }
                po.tapDialogButton("Delete");
                po.leftDetail(Duration.ofSeconds(30));
                done.add("PO " + r.number());
                po.openTab("My POs");
            }
        }
        po.openTab("PO Drafts");
        po.openDraftsSub("Drafts");
        for (int i = 0; i < 4; i++) {
            po.search(draftName());
            if (po.rowWith(draftName(), Duration.ofSeconds(4)) == null || !po.tapDraftTrash(draftName())) break;
            if (po.hasText("Delete Draft", Duration.ofSeconds(4))) po.tapDialogButton("Delete");
            po.waitListSettled(Duration.ofSeconds(15));
            done.add("draft " + draftName());
        }
        po.openDraftsSub("Templates");
        for (int i = 0; i < 4; i++) {
            po.search(templateName());
            if (!po.templateListed(templateName(), Duration.ofSeconds(4)) || !po.tapTemplateDelete(templateName())) break;
            if (po.hasText("Delete Template", Duration.ofSeconds(4))) po.tapDialogButton("Delete");
            po.waitListSettled(Duration.ofSeconds(15));
            done.add("template " + templateName());
        }
        po.clearSearch();
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("run", run());
        rec.put("at", Instant.now().toString());
        rec.put("deleted", done);
        rec.put("kept", kept);
        rec.put("levelsAndViewing", "kept (iOS) — see lastSeed for what they were before");
        record("lastSweep", rec);
        System.out.println(">>> SWEEP deleted " + done + " · kept " + kept + " · lastSeed " + KitState.read(STATE).get("lastSeed"));
    }
}
