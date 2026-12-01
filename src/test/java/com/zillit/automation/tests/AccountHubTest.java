package com.zillit.automation.tests;

import com.zillit.automation.core.KitState;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.core.WebSteps;
import com.zillit.automation.pages.AccountHubPage;
import com.zillit.automation.pages.AccountHubPage.VendorRow;
import com.zillit.automation.pages.AssetRegisterPage;
import com.zillit.automation.pages.ToolsPage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Account Hub on Android — mirrors the iOS kit (ios-e2e/account-hub, IAH-01…23) and, where Android has the screen, the
 * web kits production-setup (PS-…) and vendors (VN-…); case ids AAH-nn (the Android map's plan).
 *
 * <p>What Android has: the Tools row "Account Hub" only says "Available on web only" (AAH-01, AAH-02). Budget Builder is
 * not one of the user's modules (23 Nov), so it has no case;
 * Production Setup is Settings → Admin Settings → "Production Setup" → "Companies / Entities" (admins); Vendors is
 * Purchase Orders → "Vendors". Not on Android (reported, no cases): Budget (BU-…), Chart of Accounts (COA-…), Period
 * Close (PC-…), Forms Configuration (FC-…), the approval levels of POs / invoices / cards / petty cash / time cards
 * (AP-00…08; Deal Memo's Approvers belong to the Deal Memo kit), Production Setup's bank list, currencies, account
 * tags and tax types (PS-11…14, PS-20…43), "Mark Verified" / "Save &amp; Verify" (the web verifies, AAH-24), and the
 * PO form's typed vendors (VN-23, the PO kit).
 *
 * <p>Role slots (as on iOS): user1 = crew (not Accounts, not a project admin): sees the web-only dialogs, adds, edits
 * and deletes their own vendor; user2 = accountant AND project admin: Production Setup, a vendor Verified at once.
 *
 * <p>Data (user, 21 Nov): Production Setup is checked dry — no company and no bank is created (Android's company
 * Remove re-sends the other companies without their legal names and UK refs; Android can't delete a bank): every
 * Save is one the form refuses, and the bank dialog never gets a currency, so it can't create. Vendors: one
 * accountant vendor "e2e Android Vendor A &lt;run&gt;" (user2) and one crew vendor "e2e Android Vendor C &lt;run&gt;"
 * (user1) are created, the crew one verified on the web and edited, and both deleted (AAH-28; the SWEEP deletes any a
 * failed run leaves, recorded in {@code ~/Downloads/zillit-e2e/android-account-hub/kit-state.json → vendors}). "A vendor
 * on a PO can't be deleted" is checked read-only (AAH-27: the confirmation, then Cancel). Writes need
 * ZILLIT_ALLOW_DATA_CHANGES=true.
 *
 * <p>Android differs: the crew Create Vendor banner says vendors are "automatically marked Verified" (the web makes a
 * crew vendor Non-Verified); the list says "Unverified" where the filter and detail say "Non-Verified"; phone is
 * optional; Production Setup's entry is admin-only (the web: accountants); the company form's checks are toasts.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AccountHubTest extends RoleSuiteTest {

    private static final String KIT = "android-account-hub";

    private int run;
    private boolean vendorA, vendorC;

    @Override
    protected List<Slot> slots() {
        return List.of(
                new Slot("user1", "Crew: not in Accounts, not a project admin; Purchase Orders Viewing (Vendors)"),
                new Slot("user2", "Accountant and project admin: Production Setup (Admin Settings), vendors Verified at once"));
    }

    // ------------------------------------------------------------------ helpers

    private int run() {
        if (run == 0) {
            Object n = KitState.read(KIT).get("runCounter");
            int now = n instanceof Number x ? x.intValue() : 0;
            KitState.patch(KIT, Map.of("runCounter", now + 1));
            run = now + 1;
        }
        return run;
    }

    private String vendorA() {
        return "e2e Android Vendor A " + run();
    }

    private String vendorC() {
        return "e2e Android Vendor C " + run();
    }

    private String email(String who) {
        return "e2e-android-vendor-" + who.toLowerCase() + "-" + run() + "@example.com";
    }

    @SuppressWarnings("unchecked")
    private static List<String> recorded() {
        Object v = KitState.read(KIT).get("vendors");
        List<String> out = new ArrayList<>();
        if (v instanceof List<?> l) for (Object o : l) out.add(String.valueOf(o));
        return out;
    }

    private static void record(String name, boolean add) {
        List<String> now = recorded();
        if (add && !now.contains(name)) now.add(name);
        if (!add) now.remove(name);
        KitState.patch(KIT, Map.of("vendors", now));
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private AccountHubPage vendors(Phone p) {
        openTool(p, AccountHubPage.PURCHASE_ORDERS);
        AccountHubPage ah = new AccountHubPage(p.driver);
        assertTrue(ah.openVendorsTile(), p.slot + ": Purchase Orders → \"Vendors\" should open the vendor list. Screen: " + ah.describeScreen());
        return ah;
    }

    private AccountHubPage companyForm(Phone p) {
        p.goHome(project());
        AccountHubPage ah = new AccountHubPage(p.driver);
        requireRole(ah.openProductionSetup(), p.slot + " (" + p.who().name() + ") has no Admin Settings → Production Setup (user2 must be a project admin)");
        assertTrue(ah.openCompanies(), "\"Companies / Entities\" should open. Screen: " + ah.describeScreen());
        assertTrue(ah.openAddCompany(), "\"＋  Add company\" should open the company form. Screen: " + ah.describeScreen());
        return ah;
    }

    /**
     * The phone whose Tools list has the Account Hub row: user1, else user2. Its Tools list is left searched for
     * "Account Hub". As iOS IAH-01 (23 Nov): the row shows only with Account Hub viewing access, and the web Permission
     * grid has no Account Hub column, so no SEED can give it. The case uses whichever user has the row and says which.
     * It fails only when neither has it (24 Nov: user1 is now a fresh login, Nothing Phone, without it).
     */
    private Phone accountHubPhone() {
        List<String> seen = new ArrayList<>();
        Phone p = phoneWithToolRow("Account Hub", seen, "user1", "user2");
        if (p == null) {
            fail("Neither connected user has the Tools row \"Account Hub\": " + String.join(" · ", seen) + ". The row shows only with Account "
                    + "Hub viewing access, which the web Permission grid has no column for (iOS IAH-01), so the kit can't give it: a user who has "
                    + "it must be logged in on one of the phones");
        }
        return p;
    }

    private void webOnlyDialog(AccountHubPage ah, Phone p, String message) {
        assertTrue(ah.waitDialog(AccountHubPage.WEB_ONLY_TITLE, Duration.ofSeconds(6)), "\"Available on web only\" should show. Screen: "
                + ah.describeScreen());
        assertEquals(message, ah.dialogMessage(), "The dialog's message");
        assertEquals(1, ah.dialogButtons().size(), "One button: " + ah.dialogButtons());
        assertTrue("OK".equalsIgnoreCase(ah.dialogButtons().get(0)), "The button reads OK: " + ah.dialogButtons());
        assertTrue(ah.tapDialogButton(ah.dialogButtons().get(0)), "OK dismisses it");
        // The Tools search left the keyboard up, over the bottom navigation (24 Nov, the Samsung).
        try {
            p.driver.hideKeyboard();
        } catch (RuntimeException ignored) {
        }
        assertTrue(p.onBottomNav() && new ToolsPage(p.driver).isLoaded(Duration.ofSeconds(6)), "After OK the Tools tab is still shown");
    }

    /** Creates a vendor from the open list; true once back on the list. */
    private boolean createVendor(AccountHubPage ah, String name, String who) {
        assertTrue(ah.openCreateVendor(), "\"Add Vendor\" should open \"Create Vendor\". Screen: " + ah.describeScreen());
        assertTrue(ah.fillVendor(name, "e2e Contact", email(who), "1 e2e Street", "SL0 0NH", "London", "United Kingdom"),
                "Filling the required fields. Screen: " + ah.describeScreen());
        ah.tapCreateVendor();
        boolean back = ah.waitVendors(Duration.ofSeconds(20));
        if (back) record(name, true);
        return back;
    }

    private boolean deleteVendor(AccountHubPage ah, String name) {
        ah.searchVendors(name);
        if (ah.vendorRow(name) == null) {
            record(name, false);
            return true;
        }
        if (!ah.tapRowDelete(name)) return false;
        assertEquals("Are you sure you want to delete \"" + name + "\"? This action cannot be undone.", ah.dialogMessage(), "The confirmation");
        ah.tapDialogButton("Delete");
        boolean gone = ah.waitVendorRow(name, false, Duration.ofSeconds(15));
        if (gone) record(name, false);
        return gone;
    }

    // ------------------------------------------------------------------ the web-only rows

    @Test
    @Order(1)
    @DisplayName("AAH-00 · The connected users: user1 (crew) and user2 (accountant, admin) are different; user2 has Settings → Admin Settings → \"Production Setup\"")
    void connectedUsers() {
        Phone c = phone("user1");
        Phone a = phone("user2");
        System.out.println(">>> crew " + c.who() + " · accountant " + a.who());
        requireRole(!c.who().admin(), "user1 (" + c.who().name() + ") is a project admin — the crew slot must not be");
        requireRole(a.who().admin(), "user2 (" + a.who().name() + ") isn't a project admin — Production Setup is behind Admin Settings");
        AccountHubPage ah = new AccountHubPage(a.driver);
        assertTrue(ah.openProductionSetup(), "user2: Admin Settings → \"Production Setup\". Screen: " + ah.describeScreen());
        assertTrue(ah.hasText(AccountHubPage.PS_SUB) && ah.hasText(AccountHubPage.COMPANIES), "\"Project-wide production configuration.\" and "
                + "\"Companies / Entities\". Screen: " + ah.describeScreen());
        a.goHome(project());
        assertFalse(new AccountHubPage(c.driver).openAdminSettings(), "user1 (crew) has no Admin Settings");
        c.goHome(project());
    }

    @Test
    @Order(2)
    @DisplayName("AAH-01 · The Account Hub row: \"Available on web only\" / \"Account Hub is currently not available on mobile devices. Please log in via the web to access this tool.\" / OK; Tools stays")
    void accountHubRow() {
        Phone p = accountHubPhone();
        openTool(p, AccountHubPage.ACCOUNT_HUB);
        webOnlyDialog(new AccountHubPage(p.driver), p, AccountHubPage.AH_WEB_ONLY);
    }

    @Test
    @Order(3)
    @DisplayName("AAH-02 · The Account Hub row's ⓘ: \"{row}:\" + \"Manage production's accounts, setting up companies, budgets and approvals; … reconcile bank statements.\"")
    void accountHubInfo() {
        Phone p = accountHubPhone(); // leaves p's Tools list searched for "Account Hub"
        ToolsPage t = new ToolsPage(p.driver);
        AccountHubPage ah = new AccountHubPage(p.driver);
        String row = t.toolNames().stream().filter(n -> n.matches("(?i)account hub")).findFirst().orElse(null);
        assertTrue(row != null, p.slot + " has no Account Hub row (the tool's Viewing): " + t.toolNames());
        assertTrue(ah.tapRowInfo("(?i)account hub"), "The row's ⓘ");
        boolean header = ah.hasText(row + ":", Duration.ofSeconds(5));
        // The app appends a "More" link to the same text node (24 Nov: "… reconcile bank statements. More").
        boolean text = ah.hasTextMatching("(?s)\\Q" + AccountHubPage.AH_INFO + "\\E.*", Duration.ofSeconds(2));
        String screen = ah.describeScreen();
        ah.tapTextMatching("(?i)ok");
        assertTrue(header, "The popup's header \"" + row + ":\". Screen: " + screen);
        assertTrue(text, "The popup's text. Screen: " + screen);
    }

    // ------------------------------------------------------------------ Production Setup (dry)

    @Test
    @Order(10)
    @DisplayName("AAH-10 · The company form (dry): \"Save changes\" stays on the form with no name, then with no country; GB shows \"UK payroll\" (PAYE / Accounts Office); bad refs refused; nothing saved")
    void companyFormChecks() {
        Phone p = phone("user2");
        AccountHubPage ah = companyForm(p);
        String probe = "e2e Android check " + run();
        assertEquals("Save changes", ah.saveButtonText(), "The save bar's button");
        assertTrue(ah.hasText("COMPANY NAME *", Duration.ofSeconds(3)) && ah.hasText("LEGAL NAME", Duration.ofSeconds(2))
                && ah.hasTextContaining(AccountHubPage.LEGAL_HINT, Duration.ofSeconds(2)),
                "\"COMPANY NAME *\", \"LEGAL NAME\" (\"Registered name (Companies House)\"). Screen: " + ah.describeScreen());
        assertTrue(ah.hasText("Only if it differs from the display name above.", Duration.ofSeconds(2)), "Legal name's help line");
        assertFalse(ah.hasText("UK payroll", Duration.ofSeconds(1)), "No \"UK payroll\" before a GB country");
        ah.tapSaveCompany();
        assertTrue(ah.onCompanyForm(), "No name: the form stays (\"Company name is required\" — a toast). Screen: " + ah.describeScreen());
        assertTrue(ah.fill(AccountHubPage.NAME_HINT, probe), "Type a company name");
        ah.tapSaveCompany();
        assertTrue(ah.onCompanyForm(), "No country: the form stays (\"Country is required\")");
        assertTrue(ah.pickCompanyCountry("United Kingdom", "GB"), "COUNTRY * → \"United Kingdom  (GB)\". Screen: " + ah.describeScreen());
        assertTrue(ah.ukBlockShown(), "GB shows \"UK payroll\"");
        assertTrue(ah.hasText("PAYE REFERENCE", Duration.ofSeconds(2)) && ah.hasText("ACCOUNTS OFFICE REFERENCE", Duration.ofSeconds(2)),
                "\"PAYE REFERENCE\" and \"ACCOUNTS OFFICE REFERENCE\". Screen: " + ah.describeScreen());
        assertTrue(ah.fill(AccountHubPage.PAYE_HINT, "123") && ah.fill(AccountHubPage.AO_HINT, "123"), "Type bad PAYE / Accounts Office refs");
        ah.tapSaveCompany();
        assertTrue(ah.onCompanyForm(), "Bad refs: the form stays (\"PAYE reference must look like 123/AB456\")");
        ah.toolbarBack();
        assertTrue(ah.waitToolbarTitle(AccountHubPage.COMPANIES, Duration.ofSeconds(10)), "Back (no prompt) to Companies / Entities");
        ah.waitNoSpinner(Duration.ofSeconds(15));
        assertFalse(ah.screenTextsAll().stream().anyMatch(s -> s.contains(probe)), probe + " must not be saved");
    }

    @Test
    @Order(11)
    @DisplayName("AAH-14 · The bank dialog (dry): \"＋ Add bank account\" → \"Add Bank Account\"; Save stays open with no name, no number, no currency; Cancel creates nothing")
    void bankFormChecks() {
        Phone p = phone("user2");
        AccountHubPage ah = companyForm(p);
        assertTrue(ah.openBankForm(), "\"＋ Add bank account\" should open \"Add Bank Account\". Screen: " + ah.describeScreen());
        assertTrue(ah.hasTextContaining("Account holder:", Duration.ofSeconds(2)), "\"Account holder: …\" line");
        assertTrue(ah.hasText("BANK NAME *", Duration.ofSeconds(2)) && ah.hasText("ACCOUNT NUMBER *", Duration.ofSeconds(1))
                && ah.hasText("CURRENCY *", Duration.ofSeconds(1)), "The dialog's fields. Screen: " + ah.describeScreen());
        System.out.println(">>> currency starts " + (ah.hasText("Select currency", Duration.ofSeconds(1)) ? "blank (\"Select currency\")" : "— hint not in the tree"));
        ah.tapDialogButton("Save");
        assertTrue(ah.bankFormOpen(), "No bank name: the dialog stays (\"Bank name is required\" — a toast)");
        assertTrue(ah.typeInField(AccountHubPage.BANK_NAME_HINT, "e2e Android bank check " + run()), "Type a bank name");
        ah.tapDialogButton("Save");
        assertTrue(ah.bankFormOpen(), "No account number: the dialog stays (\"Account number is required\")");
        assertTrue(ah.typeInField(AccountHubPage.BANK_NUMBER_HINT, "12345678"), "Type an account number");
        ah.tapDialogButton("Save");
        assertTrue(ah.bankFormOpen(), "No currency: the dialog stays (\"Currency is required\") — nothing is created");
        ah.tapDialogButton("Cancel");
        assertFalse(ah.bankFormOpen(), "Cancel closes the dialog");
        assertTrue(ah.hasText("Select bank account (optional)", Duration.ofSeconds(3)) || ah.scrollToText("Select bank account (optional)"),
                "No bank linked");
        ah.toolbarBack();
    }

    // ------------------------------------------------------------------ Vendors

    @Test
    @Order(20)
    @DisplayName("AAH-20 · Create Vendor (user1, crew): the banner; \"Create Vendor\" empty → \"Vendor / Company Name is required\", \"Contact person is required\", … \"Country is required\"; nothing saved")
    void vendorRequiredFields() {
        Phone p = phone("user1");
        AccountHubPage ah = vendors(p);
        assertEquals(AccountHubPage.VENDOR_SEARCH_HINT, ah.vendorSearchHint(), "Search hint");
        assertTrue(ah.openCreateVendor(), "\"Add Vendor\" → \"Create Vendor\". Screen: " + ah.describeScreen());
        String banner = ah.banner();
        System.out.println(">>> crew banner: " + banner + (AccountHubPage.CREW_BANNER.equals(banner)
                ? " (FINDING: the web makes a crew vendor Non-Verified, VN-12)" : ""));
        assertEquals(AccountHubPage.CREW_BANNER, banner, "The non-accountant banner");
        ah.tapCreateVendor();
        List<String> texts = ah.formTexts();
        List<String> missing = AccountHubPage.REQUIRED_ERRORS.stream().filter(e -> !texts.contains(e)).toList();
        System.out.println(">>> errors shown: " + texts.stream().filter(t -> t.endsWith("required")).toList()
                + (texts.contains("Please enter a phone number") ? "" : " (phone is optional on Android)"));
        assertTrue(ah.waitToolbarTitle("Create Vendor", Duration.ofSeconds(2)), "The form stays");
        ah.cancelVendorForm();
        assertTrue(missing.isEmpty(), "Inline errors missing: " + missing);
    }

    @Test
    @Order(21)
    @DisplayName("AAH-21 · Formats (user1, dry): \"Please enter a valid email address\", \"Phone number must be at least 5 digits\"; a started bank → \"Bank name is required\", \"Account holder name is required\", \"Account number is required\"")
    void vendorFormats() {
        Phone p = phone("user1");
        AccountHubPage ah = vendors(p);
        assertTrue(ah.openCreateVendor(), "\"Create Vendor\" should open");
        assertTrue(ah.fillVendor("e2e Android check " + run(), "e2e Contact", "not-an-email", "1 e2e Street", "SL0 0NH", "London", "United Kingdom"),
                "Fill the form with a bad email. Screen: " + ah.describeScreen());
        assertTrue(ah.pickFromSheet("+44", "United Kingdom", "United Kingdom"), "Phone code \"United Kingdom (+44)\"");
        assertTrue(ah.fill(AccountHubPage.V_PHONE_HINT, "123"), "Phone \"123\"");
        assertTrue(ah.fill(AccountHubPage.V_SORT_HINT, "12-34-56"), "Only a sort code in BANK DETAILS");
        ah.tapCreateVendor();
        List<String> texts = ah.formTexts();
        List<String> want = List.of("Please enter a valid email address", "Phone number must be at least 5 digits", "Bank name is required",
                "Account holder name is required", "Account number is required");
        List<String> missing = want.stream().filter(e -> !texts.contains(e)).toList();
        boolean stays = ah.waitToolbarTitle("Create Vendor", Duration.ofSeconds(2));
        ah.cancelVendorForm();
        assertTrue(stays, "The form stays (nothing saved)");
        assertTrue(missing.isEmpty(), "Inline errors missing: " + missing + " · shown " + texts.stream().filter(t -> t.contains("required")
                || t.contains("valid") || t.contains("digits")).toList());
    }

    @Test
    @Order(22)
    @DisplayName("AAH-22 · user2 (accountant) adds \"e2e Android Vendor A <run>\": no banner; listed \"Verified\"; user1's open Vendors list shows it live")
    void accountantVendor() {
        requireDataChanges("creates the run's accountant vendor (deleted in AAH-28)");
        AccountHubPage watch = vendors(phone("user1"));
        watch.searchVendors("e2e Android Vendor");
        AccountHubPage ah = vendors(phone("user2"));
        assertTrue(ah.openCreateVendor(), "\"Create Vendor\" should open");
        assertTrue(ah.banner().isEmpty(), "No banner for an accountant: '" + ah.banner() + "'");
        ah.cancelVendorForm();
        assertTrue(createVendor(ah, vendorA(), "a"), "Create Vendor should save and go back to the list (\"Vendor created successfully\"). Screen: "
                + ah.describeScreen());
        vendorA = true;
        ah.searchVendors(vendorA());
        VendorRow row = ah.vendorRow(vendorA());
        assertNotNull(row, vendorA() + " should be listed");
        assertEquals("Verified", row.status(), "An accountant's vendor is Verified at once");
        boolean live = watch.waitVendorRow(vendorA(), true, Duration.ofSeconds(20));
        assertTrue(live, "user1's open Vendors list didn't show " + vendorA() + " within 20 s");
    }

    @Test
    @Order(23)
    @DisplayName("AAH-23 · user1 (crew) adds \"e2e Android Vendor C <run>\": listed \"Unverified\", detail \"Non-Verified\" (the banner says Verified: reported); user2's open list shows it live")
    void crewVendor() {
        requireDataChanges("creates the run's crew vendor (deleted in AAH-28)");
        AccountHubPage watch = vendors(phone("user2"));
        watch.searchVendors("e2e Android Vendor");
        AccountHubPage ah = vendors(phone("user1"));
        assertTrue(createVendor(ah, vendorC(), "c"), "Create Vendor should save and go back to the list. Screen: " + ah.describeScreen());
        vendorC = true;
        ah.searchVendors(vendorC());
        VendorRow row = ah.vendorRow(vendorC());
        assertNotNull(row, vendorC() + " should be listed");
        System.out.println(">>> crew vendor: " + row);
        boolean live = watch.waitVendorRow(vendorC(), true, Duration.ofSeconds(20));
        assertTrue(ah.openVendorDetail(vendorC()), "Its detail should open");
        String badge = ah.detailBadge();
        ah.toolbarBack();
        assertEquals("Unverified", row.status(), "A crew vendor is Unverified on the list (web VN-12: Non-Verified; the Android banner says Verified)");
        assertEquals("Non-Verified", badge, "The detail's badge");
        if (!live) {
            // Evidence for the finding: how late it came, or that it never did without a refresh.
            long t0 = System.currentTimeMillis();
            boolean late = watch.waitVendorRow(vendorC(), true, Duration.ofSeconds(40));
            fail("user2's open Vendors list didn't show " + vendorC() + " within 20 s (FINDING: "
                    + (late ? "it came " + (20 + (System.currentTimeMillis() - t0) / 1000) + " s after the create" : "not within 60 s without a refresh") + ")");
        }
    }

    @Test
    @Order(24)
    @DisplayName("AAH-24 · The web accountant verifies the crew vendor (Android has no Mark Verified): user1's open list reads \"Verified\" live")
    void webVerifies() {
        requireDataChanges("the web verifies the run's crew vendor");
        assertTrue(vendorC || recorded().contains(vendorC()), "The crew vendor wasn't created (AAH-23)");
        AccountHubPage ah = vendors(phone("user1"));
        ah.searchVendors(vendorC());
        List<Object> r = web("account-hub", "AAH-24: Mark Verified", WebSteps.from("./account-hub.mjs", "verifyVendor", vendorC()));
        System.out.println(">>> web: " + r.get(0));
        String status = "";
        long t0 = System.currentTimeMillis();
        while (!"Verified".equals(status) && System.currentTimeMillis() - t0 < 20_000) {
            VendorRow row = ah.vendorRow(vendorC());
            status = row == null ? "" : row.status();
            if (!"Verified".equals(status)) sleep(1000);
        }
        assertEquals("Verified", status, "user1's open list should read Verified within 20 s");
    }

    @Test
    @Order(25)
    @DisplayName("AAH-25 · user1 edits their vendor: \"Edit Vendor\" → \"Save Changes\" (\"Vendor updated\"); the status after is recorded (the web sends a crew edit back to Non-Verified)")
    void crewEdits() {
        requireDataChanges("edits the run's crew vendor");
        assertTrue(vendorC || recorded().contains(vendorC()), "The crew vendor wasn't created (AAH-23)");
        AccountHubPage ah = vendors(phone("user1"));
        ah.searchVendors(vendorC());
        assertTrue(ah.openVendorDetail(vendorC()), "The vendor's detail should open");
        assertTrue(ah.openEditVendor(), "\"Edit\" → \"Edit Vendor\". Screen: " + ah.describeScreen());
        assertEquals("Save Changes", ah.textOf("btnCreate"), "The edit form's button");
        assertTrue(ah.fill("e2e Contact", "e2e Contact edited"), "Change the contact person");
        ah.tapCreateVendor();
        assertFalse(ah.waitToolbarTitle("Edit Vendor", Duration.ofSeconds(1)), "Save Changes closes the form. Screen: " + ah.describeScreen());
        boolean shown = ah.hasText("e2e Contact edited", Duration.ofSeconds(10)) || ah.scrollToText("e2e Contact edited");
        String badge = ah.detailBadge();
        System.out.println(">>> after the crew edit: " + badge + (badge.equals("Non-Verified") ? " (as the web)" : " (FINDING: the web sends it back to Non-Verified)"));
        ah.toolbarBack();
        assertTrue(shown, "The detail shows the edited contact");
    }

    @Test
    @Order(26)
    @DisplayName("AAH-26 · What user1 may do: no Delete on user2's vendor (only on their own); no Edit on its page; Filter \"Added By Me\" lists only their own")
    void crewLimits() {
        assertTrue((vendorA || recorded().contains(vendorA())) && (vendorC || recorded().contains(vendorC())),
                "The run's vendors weren't both created (AAH-22, AAH-23)");
        AccountHubPage ah = vendors(phone("user1"));
        ah.searchVendors("e2e Android Vendor");
        VendorRow a = ah.vendorRow(vendorA()), c = ah.vendorRow(vendorC());
        assertNotNull(a, vendorA() + " is listed for user1");
        assertNotNull(c, vendorC() + " is listed for user1");
        assertFalse(a.delete(), "No Delete on user2's vendor");
        assertTrue(c.delete(), "Delete on user1's own vendor");
        assertTrue(ah.openVendorDetail(vendorA()), "user2's vendor's detail");
        assertFalse(ah.detailEditShown(), "No Edit on user2's vendor");
        ah.toolbarBack();
        assertTrue(ah.waitVendors(Duration.ofSeconds(10)), "Back on the list");
        assertTrue(ah.filterVendors("optionMine"), "Filter → \"Added By Me\"");
        assertEquals("Added By Me", ah.filterLabel(), "The filter button names the choice");
        ah.searchVendors("e2e Android Vendor");
        boolean own = ah.vendorRow(vendorC()) != null, other = ah.vendorRow(vendorA()) != null;
        ah.filterVendors("optionAll");
        assertTrue(own, "\"Added By Me\" lists " + vendorC());
        assertFalse(other, "\"Added By Me\" doesn't list user2's " + vendorA());
    }

    @Test
    @Order(27)
    @DisplayName("AAH-27 · A vendor on a PO (read only): user2's \"Delete\" asks \"Delete Vendor\" / \"Are you sure you want to delete \"{name}\"? This action cannot be undone.\" → Cancel; the vendor stays")
    void poVendorReadOnly() {
        Phone p = phone("user2");
        openTool(p, AssetRegisterPage.TOOL_NAMES);
        AssetRegisterPage ar = new AssetRegisterPage(p.driver);
        String vendor = "";
        if (ar.isList(Duration.ofSeconds(30))) {
            ar.resetAll();
            vendor = ar.visibleCards().stream().map(AssetRegisterPage.Card::vendor).filter(v -> !v.isBlank() && !"—".equals(v)).findFirst().orElse("");
        }
        assertTrue(!vendor.isEmpty(), "BLOCKED (test data): no vendor on a posted PO line found (user2's Asset Register lists none)");
        System.out.println(">>> vendor on a posted PO: " + vendor);
        AccountHubPage ah = vendors(p);
        ah.searchVendors(vendor);
        VendorRow row = ah.vendorRow(vendor);
        assertNotNull(row, vendor + " should be on user2's Vendors list");
        assertTrue(row.delete(), "An accountant gets Delete on any vendor");
        assertTrue(ah.tapRowDelete(vendor), "Delete asks \"Delete Vendor\"");
        assertEquals("Are you sure you want to delete \"" + vendor + "\"? This action cannot be undone.", ah.dialogMessage(), "The confirmation");
        assertTrue(ah.dialogButtons().containsAll(List.of("Delete", "Cancel")), "Delete / Cancel: " + ah.dialogButtons());
        ah.tapDialogButton("Cancel");
        assertNotNull(ah.vendorRow(vendor), "Cancel: the vendor stays");
        System.out.println(">>> read only (user, 21 Nov): the server's refusal (web: \"This vendor is linked to purchase order and cannot be deleted.\") isn't exercised");
    }

    @Test
    @Order(28)
    @DisplayName("AAH-28 · Deletes: user1 deletes their vendor, user2 theirs (\"Delete Vendor\" → Delete); gone, and gone live from the other's open list")
    void deleteVendors() {
        requireDataChanges("deletes the run's vendors");
        List<String> out = new ArrayList<>();
        if (vendorC || recorded().contains(vendorC())) {
            AccountHubPage watch = vendors(phone("user2"));
            watch.searchVendors(vendorC());
            AccountHubPage ah = vendors(phone("user1"));
            boolean gone = deleteVendor(ah, vendorC());
            boolean liveGone = watch.waitVendorRow(vendorC(), false, Duration.ofSeconds(20));
            out.add("user1 deletes " + vendorC() + ": " + (gone ? "gone" : "STILL listed") + " · user2's list " + (liveGone ? "dropped it" : "STILL shows it"));
        }
        if (vendorA || recorded().contains(vendorA())) {
            AccountHubPage watch = vendors(phone("user1"));
            watch.searchVendors(vendorA());
            AccountHubPage ah = vendors(phone("user2"));
            boolean gone = deleteVendor(ah, vendorA());
            boolean liveGone = watch.waitVendorRow(vendorA(), false, Duration.ofSeconds(20));
            out.add("user2 deletes " + vendorA() + ": " + (gone ? "gone" : "STILL listed") + " · user1's list " + (liveGone ? "dropped it" : "STILL shows it"));
        }
        System.out.println(">>> " + out);
        assertTrue(!out.isEmpty(), "No run vendors to delete (AAH-22 / AAH-23 didn't create them)");
        assertTrue(out.stream().allMatch(s -> s.contains(": gone") && s.contains("dropped it")), "Deletes: " + out);
    }

    // ------------------------------------------------------------------ SWEEP

    @Test
    @Order(99)
    @DisplayName("SWEEP · user2 (accountant) deletes any \"e2e Android Vendor …\" a failed run left (recorded in kit-state)")
    void sweep() {
        requireDataChanges("deletes the kit's leftover vendors");
        List<String> left = recorded();
        if (left.isEmpty()) {
            System.out.println(">>> SWEEP: no kit vendors left");
            return;
        }
        AccountHubPage ah = vendors(phone("user2"));
        List<String> stuck = new ArrayList<>();
        for (String name : left) if (!deleteVendor(ah, name)) stuck.add(name);
        assertTrue(stuck.isEmpty(), "Kit vendors not deleted: " + stuck);
    }
}
