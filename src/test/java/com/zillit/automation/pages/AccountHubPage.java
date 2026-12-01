package com.zillit.automation.pages;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.By;
import org.openqa.selenium.Rectangle;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * What of Account Hub the Android app offers (origin/development, 21 Nov):
 *
 * <ul>
 *   <li><b>The Tools row</b> "Account Hub" opens nothing: an AlertDialog "Available on web only"
 *       with one "OK". Each row's ⓘ ({@code infoIv}) opens the info popup ("{row}:" + text, "Ok", "Watch Video").</li>
 *   <li><b>Production Setup</b> — Settings → "Admin Settings" (admins) → "Production Setup" → "Companies / Entities".
 *       Built in code, no ids except the toolbar and {@code btnSave}; the company form validates with TOASTS
 *       (unreadable on Android 12+), so a refused Save is seen as the form staying open. "＋ Add bank account" opens
 *       "Add Bank Account", which creates the bank at once on a valid Save (only the dry checks are done here).</li>
 *   <li><b>Vendors</b> — Tools → Purchase Orders → "Vendors" ({@code VendorListActivity}: {@code etSearch} "Search
 *       vendors…", {@code btnFilter}, {@code recyclerVendors} rows {@code tvVendorName} / {@code tvVendorStatus}
 *       "Verified" / "Unverified" / {@code tvAddedBy} / {@code btnDeleteVendor}, FAB {@code fabAddVendor}). The
 *       Create / Edit Vendor form is built in code (fields found by hint); its errors show INLINE under each field.</li>
 * </ul>
 */
public class AccountHubPage extends IdScreenPage {

    public static final String[] ACCOUNT_HUB = {"Account Hub"};
    public static final String[] PURCHASE_ORDERS = {"Purchase Orders", "Purchase Order"};

    public static final String WEB_ONLY_TITLE = "Available on web only";
    public static final String AH_WEB_ONLY = "Account Hub is currently not available on mobile devices. Please log in via the web to access this tool.";
    public static final String AH_INFO = "Manage production's accounts, setting up companies, budgets and approvals; processing purchase "
            + "orders, invoices, expense cards, petty cash and payroll. Post everything to the ledger, make payments and reconcile bank statements.";

    // Production Setup
    public static final String PS_TITLE = "Production Setup";
    public static final String PS_SUB = "Project-wide production configuration.";
    public static final String COMPANIES = "Companies / Entities";
    public static final String COMPANIES_DESC = "Legal entities that own the project's production bank accounts.";
    public static final String NAME_HINT = "e.g. Acme Productions Ltd";
    public static final String LEGAL_HINT = "Registered name (Companies House)";
    public static final String PAYE_HINT = "e.g. 123/AB456";
    public static final String AO_HINT = "e.g. 123PA00012345";
    public static final String BANK_NAME_HINT = "e.g. Barclays";
    public static final String BANK_NUMBER_HINT = "e.g. 40183762";

    // Vendors
    public static final String VENDORS = "Vendors";
    public static final String VENDOR_SEARCH_HINT = "Search vendors…";
    public static final String CREW_BANNER = "Vendors created here are automatically marked Verified and available for PO assignment immediately.";
    public static final String V_NAME_HINT = "e.g. Pinewood Studios Ltd";
    public static final String V_CONTACT_HINT = "e.g. Margaret Thornton";
    public static final String V_EMAIL_HINT = "e.g. bookings@studio.co.uk";
    public static final String V_PHONE_HINT = "Phone number";
    public static final String V_LINE1_HINT = "Street address";
    public static final String V_CITY_HINT = "e.g. London";
    public static final String V_POSTAL_HINT = "e.g. SL0 0NH";
    public static final String V_SORT_HINT = "e.g. 12-34-56";
    public static final List<String> REQUIRED_ERRORS = List.of("Vendor / Company Name is required", "Contact person is required",
            "Email is required", "Address line 1 is required", "City is required", "Postal code is required", "Country is required");

    public AccountHubPage(AndroidDriver driver) {
        super(driver);
    }

    // ------------------------------------------------------------------ dialogs

    /** The dialog's title: android:id/alertTitle, or the app's own AppCompat {@code alertTitle} (A001T, 23 Nov). */
    public String dialogTitle() {
        String t = firstText(AppiumBy.id("android:id/alertTitle"));
        return t.isEmpty() ? firstText(AppiumBy.id(driver.getCurrentPackage() + ":id/alertTitle")) : t;
    }

    public String dialogMessage() {
        return firstText(AppiumBy.id("android:id/message"));
    }

    public List<String> dialogButtons() {
        List<String> out = new ArrayList<>();
        for (String id : new String[]{"android:id/button1", "android:id/button2", "android:id/button3"}) {
            try {
                for (WebElement b : driver.findElements(AppiumBy.id(id))) out.add(String.valueOf(b.getText()).trim());
            } catch (WebDriverException ignored) {
            }
        }
        return out;
    }

    private String firstText(By by) {
        try {
            List<WebElement> t = driver.findElements(by);
            return t.isEmpty() ? "" : String.valueOf(t.get(0).getText()).trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    public boolean waitDialog(String title, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (title.equalsIgnoreCase(dialogTitle())) return true;
            pause(300);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    // ------------------------------------------------------------------ Tools rows

    /** Taps the ⓘ of the Tools row whose label matches {@code regex} (same row as its {@code nameTv}). */
    public boolean tapRowInfo(String regex) {
        try {
            for (WebElement n : driver.findElements(byId("nameTv"))) {
                if (!String.valueOf(n.getText()).trim().matches(regex)) continue;
                Rectangle r = n.getRect();
                int mid = r.getY() + r.getHeight() / 2;
                for (WebElement i : driver.findElements(byId("infoIv"))) {
                    Rectangle ir = i.getRect();
                    if (ir.getY() <= mid && mid <= ir.getY() + ir.getHeight()) {
                        i.click();
                        pause(1000);
                        return true;
                    }
                }
            }
        } catch (WebDriverException ignored) {
        }
        return false;
    }

    // ------------------------------------------------------------------ Production Setup

    /** Settings → "Admin Settings" (only admins have it). False when the button isn't there. */
    public boolean openAdminSettings() {
        SettingsPage s = new SettingsPage(driver);
        if (!s.openSettingsTab() || !s.isLoaded(Duration.ofSeconds(15))) return false;
        if (!s.tapAdminSettings()) return false;
        pause(1500);
        return true;
    }

    public boolean openProductionSetup() {
        if (!openAdminSettings()) return false;
        if (!scrollToText(PS_TITLE) || !tapText(PS_TITLE)) return false;
        return waitToolbarTitle(PS_TITLE, Duration.ofSeconds(15));
    }

    public boolean openCompanies() {
        if (!tapText(COMPANIES)) return false;
        boolean ok = waitToolbarTitle(COMPANIES, Duration.ofSeconds(15));
        waitNoSpinner(Duration.ofSeconds(20));
        return ok;
    }

    /** The companies' names as their cards show them (scrolled through). */
    public List<String> screenTextsAll() {
        scrollToTop();
        return screenTextsScrolled(8);
    }

    public boolean openAddCompany() {
        if (!scrollToTextMatching(".*Add company.*") || !tapTextMatching(".*Add company")) return false;
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            if (toolbarTitle().toUpperCase(Locale.ROOT).contains("ADD COMPANY") && el("btnSave") != null) {
                waitNoSpinner(Duration.ofSeconds(15));
                return true;
            }
            pause(500);
        }
        return false;
    }

    public boolean onCompanyForm() {
        return toolbarTitle().toUpperCase(Locale.ROOT).contains("ADD COMPANY") && el("btnSave") != null;
    }

    public String saveButtonText() {
        return textOf("btnSave");
    }

    /** Taps "Save changes"; a refused form stays (the reason is a toast). */
    public void tapSaveCompany() {
        tapId("btnSave");
        pause(2500);
    }

    /** Opens the "COUNTRY *" list and picks "{name}  ({code})". */
    public boolean pickCompanyCountry(String name, String code) {
        scrollToTop();
        if (!tapText("Select country") && !tapTextContaining("Select country")) return false;
        pause(800);
        String item = name + "  (" + code + ")";
        try {
            driver.findElement(AppiumBy.androidUIAutomator("new UiScrollable(new UiSelector().scrollable(true)).setMaxSearchSwipes(40)"
                    + ".scrollIntoView(new UiSelector().text(\"" + q(item) + "\"))"));
        } catch (WebDriverException ignored) {
        }
        return tapText(item);
    }

    public boolean ukBlockShown() {
        return hasText("UK payroll", Duration.ofSeconds(2)) || scrollToText("UK payroll");
    }

    /** Types into a field found by its hint (scrolling the form down, then up). */
    public boolean fill(String hint, String value) {
        for (int i = 0; i < 6; i++) {
            if (findField(hint) != null) return typeInField(hint, value);
            swipeUp();
        }
        for (int i = 0; i < 10; i++) {
            if (findField(hint) != null) return typeInField(hint, value);
            swipeDown();
        }
        return false;
    }

    public boolean openBankForm() {
        if (!scrollToTextMatching(".*Add bank account.*") || !tapTextMatching(".*Add bank account")) return false;
        return waitDialog("Add Bank Account", Duration.ofSeconds(6));
    }

    public boolean bankFormOpen() {
        return "Add Bank Account".equalsIgnoreCase(dialogTitle());
    }

    // ------------------------------------------------------------------ Vendors

    public boolean openVendorsTile() {
        if (!waitToolbarTitle("Purchase Orders", Duration.ofSeconds(15))) return false;
        if (!tapText(VENDORS)) return false;
        return waitVendors(Duration.ofSeconds(30));
    }

    public boolean waitVendors(Duration timeout) {
        if (!waitToolbarTitle(VENDORS, timeout)) return false;
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (el("progressBar") == null && (el("tvVendorName") != null || el("tvEmptyMessage") != null)) return true;
            pause(500);
        }
        return false;
    }

    public String vendorSearchHint() {
        WebElement e = el("etSearch");
        try {
            String h = e == null ? "" : e.getAttribute("hint");
            return h == null || "null".equals(h) ? "" : h.trim();
        } catch (WebDriverException x) {
            return "";
        }
    }

    public void searchVendors(String q) {
        typeIn("etSearch", q);
        pause(1200);
    }

    public record VendorRow(String name, String status, String addedBy, boolean delete) {
    }

    private static String sub(WebElement row, By by) {
        try {
            List<WebElement> els = row.findElements(by);
            return els.isEmpty() ? "" : String.valueOf(els.get(0).getText()).trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    /**
     * The vendor rows on screen. The list reloads live on the vendor sockets, and a reload re-binds the rows in the middle
     * of a read (24 Nov, AAH-26: vendor C was on screen but dropped from the read), so a read that hits a stale row is
     * done again.
     */
    public List<VendorRow> vendorRows() {
        for (int attempt = 0; attempt < 4; attempt++) {
            try {
                return readVendorRows();
            } catch (WebDriverException stale) {
                pause(500);
            }
        }
        return new ArrayList<>();
    }

    /** The vendor rows, read from one page-source snapshot (IdScreenPage: row lookups dropped vendor C, 24 Nov). */
    private List<VendorRow> readVendorRows() {
        List<VendorRow> out = new ArrayList<>();
        for (org.w3c.dom.Element r : rowNodes(snapshot(), "recyclerVendors", "tvVendorName")) {
            String name = textIn(r, "tvVendorName");
            if (name.isEmpty()) continue;
            out.add(new VendorRow(name, textIn(r, "tvVendorStatus"), textIn(r, "tvAddedBy"),
                    !nodes(r, ".//*[" + ridIs("btnDeleteVendor") + "]").isEmpty()));
        }
        return out;
    }

    public VendorRow vendorRow(String name) {
        return vendorRows().stream().filter(v -> v.name().equals(name)).findFirst().orElse(null);
    }

    /** Waits (the list reloads live on the vendor sockets) for the row's presence / absence. */
    public boolean waitVendorRow(String name, boolean present, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if ((vendorRow(name) != null) == present) return true;
            pause(800);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    public String emptyMessage() {
        return textOf("tvEmptyMessage");
    }

    public boolean tapRowDelete(String name) {
        try {
            WebElement rv = el("recyclerVendors");
            if (rv == null) return false;
            for (WebElement r : rv.findElements(By.xpath("./*"))) {
                if (name.equals(sub(r, byId("tvVendorName")))) {
                    List<WebElement> d = r.findElements(byId("btnDeleteVendor"));
                    if (d.isEmpty()) return false;
                    d.get(0).click();
                    return waitDialog("Delete Vendor", Duration.ofSeconds(5));
                }
            }
        } catch (WebDriverException ignored) {
        }
        return false;
    }

    public boolean openVendorDetail(String name) {
        try {
            WebElement rv = el("recyclerVendors");
            if (rv == null) return false;
            for (WebElement r : rv.findElements(By.xpath("./*"))) {
                List<WebElement> n = r.findElements(byId("tvVendorName"));
                if (!n.isEmpty() && name.equals(String.valueOf(n.get(0).getText()).trim())) {
                    n.get(0).click();
                    return shown("tvVerifiedBadge", Duration.ofSeconds(15));
                }
            }
        } catch (WebDriverException ignored) {
        }
        return false;
    }

    public String detailBadge() {
        return textOf("tvVerifiedBadge");
    }

    public boolean detailEditShown() {
        scrollToId("btnEditVendor");
        return el("btnEditVendor") != null;
    }

    /** Filter → All / Verified / Non-Verified / Added By Me ({@code optionAll} …). */
    public boolean filterVendors(String optionId) {
        if (!tapId("btnFilter")) return false;
        pause(800);
        boolean ok = tapId(optionId);
        pause(1000);
        return ok;
    }

    public String filterLabel() {
        return textOf("btnFilter");
    }

    public boolean openCreateVendor() {
        if (!tapId("fabAddVendor")) return false;
        return waitToolbarTitle("Create Vendor", Duration.ofSeconds(15)) && shown("btnCreate", Duration.ofSeconds(5));
    }

    public String banner() {
        return textOf("tvInfoBanner");
    }

    public void tapCreateVendor() {
        hideKeyboard();
        tapId("btnCreate");
        pause(3000);
    }

    public void cancelVendorForm() {
        hideKeyboard();
        if (!tapId("btnCancel")) back();
        pause(1000);
        if (!dialogTitle().isEmpty()) tapDialogButton("Discard");
    }

    /** Every text on the form (the inline errors included), scrolled top to bottom. */
    public List<String> formTexts() {
        pause(900);
        for (int i = 0; i < 8; i++) swipeDown();
        LinkedHashSet<String> all = new LinkedHashSet<>(screenTexts());
        int still = 0;
        for (int i = 0; i < 14 && still < 2; i++) {
            int before = all.size();
            swipeUp();
            all.addAll(screenTexts());
            still = all.size() == before ? still + 1 : 0;
        }
        return new ArrayList<>(all);
    }

    /** Picks from a SearchableBottomSheet (country / phone code): types into its search, taps the row starting with {@code label}. */
    public boolean pickFromSheet(String pickerHint, String query, String labelStart) {
        // The field may be above (fillVendor ends at the bottom, on Country) or below: look up first, then down.
        for (int i = 0; i < 6 && findField(pickerHint) == null; i++) swipeDown();
        for (int i = 0; i < 8 && findField(pickerHint) == null; i++) swipeUp();
        WebElement f = findField(pickerHint);
        if (f == null) return false;
        try {
            f.click();
        } catch (WebDriverException e) {
            return false;
        }
        if (!shown("rvPickerItems", Duration.ofSeconds(6))) return false;
        typeIn("etSearch", query);
        pause(800);
        try {
            for (WebElement r : driver.findElements(byId("tvLabel"))) {
                if (String.valueOf(r.getText()).trim().startsWith(labelStart)) {
                    r.click();
                    pause(900);
                    return true;
                }
            }
        } catch (WebDriverException ignored) {
        }
        back();
        return false;
    }

    /**
     * Fills a vendor's required fields. The postcode goes before the city (its lookup runs when it loses focus and
     * needs a country, so none runs) and the country last.
     */
    public boolean fillVendor(String name, String contact, String email, String line1, String postal, String city, String country) {
        boolean ok = fill(V_NAME_HINT, name) && fill(V_CONTACT_HINT, contact) && fill(V_EMAIL_HINT, email)
                && fill(V_LINE1_HINT, line1) && fill(V_POSTAL_HINT, postal) && fill(V_CITY_HINT, city);
        if (!ok) return false;
        hideKeyboard();
        return pickFromSheet("Select country", country, country);
    }

    public boolean openEditVendor() {
        if (!detailEditShown() || !tapId("btnEditVendor")) return false;
        return waitToolbarTitle("Edit Vendor", Duration.ofSeconds(20)) && shown("btnCreate", Duration.ofSeconds(5));
    }
}
