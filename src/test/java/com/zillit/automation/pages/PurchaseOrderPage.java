package com.zillit.automation.pages;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.By;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.Rectangle;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Tools → Purchase Order (Account Hub crew module, {@code ui/po/**} on origin/development): the
 * landing "PURCHASE ORDERS" (All Purchase Orders / Vendors / Invoices tiles), the PO list
 * ({@code POListActivity}: tabs, search, Filters sheet, Drafts / Templates), the native form
 * ({@code NativePOFormActivity}: CREATE PO / EDIT PO / CREATE TEMPLATE) and the detail
 * ({@code PODetailActivity}).
 *
 * <p>Locator facts (android-map-po-invoices.md §0): toolbar titles are textAllCaps; the list,
 * detail and sheets have resource ids; the whole form body is built in code WITHOUT ids — every
 * field is the EditText right after its upper-cased label ("QTY *", "UNIT PRICE (£) *"), picker
 * fields are non-focusable EditTexts that open a {@code SearchableBottomSheet}
 * ({@code tvPickerTitle} / {@code etSearch} / rows {@code tvLabel}), and every pick or error
 * display rebuilds the form, so nothing is cached between steps.
 */
public class PurchaseOrderPage extends IdScreenPage {

    public static final String[] TOOL_NAMES = {"Purchase Order", "Purchase Orders"};
    public static final String TITLE_LIST = "PURCHASE ORDERS";
    public static final String TITLE_CREATE = "CREATE PO";
    public static final String TITLE_EDIT = "EDIT PO";
    public static final String TITLE_CREATE_TEMPLATE = "CREATE TEMPLATE";
    public static final String TITLE_DETAIL = "PURCHASE ORDER";
    public static final List<String> FORM_TITLES = List.of(TITLE_CREATE, TITLE_EDIT, TITLE_CREATE_TEMPLATE, "EDIT TEMPLATE");
    /** Landing tiles: title, subtitle. */
    public static final String[][] TILES = {
            {"All Purchase Orders", "View, create & track POs"},
            {"Vendors", "View and manage vendors"},
            {"Invoices", "Process and approve invoices"}};
    public static final String FIX_ERRORS = "Please fix the errors below:";
    /** The detail's action ids a crew user / approver can be shown (nothing accountant-only exists on Android). */
    public static final List<String> DETAIL_ACTIONS = List.of("btnApprove", "btnReject", "btnEdit", "btnDelete",
            "btnViewPdf", "btnHistory", "btnQuery", "btnViewAttachment");

    /** One row of the PO list (tvPoNumber · tvStatus · tvVendor · tvDescription · tvAmount). */
    public record Row(String number, String status, String vendor, String description, String amount, WebElement el) {
        public String text() {
            return String.join(" · ", number, status, vendor, description, amount);
        }

        @Override
        public String toString() {
            return text();
        }
    }

    public PurchaseOrderPage(AndroidDriver driver) {
        super(driver);
    }

    // ------------------------------------------------------------ small helpers

    protected static String str(WebElement e) {
        try {
            return e == null ? "" : String.valueOf(e.getText()).trim();
        } catch (WebDriverException x) {
            return "";
        }
    }

    protected WebElement firstEl(By by) {
        try {
            for (WebElement e : driver.findElements(by)) {
                if (e.isDisplayed()) return e;
            }
        } catch (WebDriverException ignored) {
        }
        return null;
    }

    protected static String within(WebElement scope, By by) {
        try {
            List<WebElement> l = scope.findElements(by);
            return l.isEmpty() ? "" : str(l.get(0));
        } catch (WebDriverException e) {
            return "";
        }
    }

    private static String tvStarts(String prefix) {
        return "new UiSelector().className(\"android.widget.TextView\").textStartsWith(\"" + q(prefix) + "\")";
    }

    private static String tvText(String exact) {
        return "new UiSelector().className(\"android.widget.TextView\").text(\"" + q(exact) + "\")";
    }

    private static String etText(String exact) {
        return "new UiSelector().className(\"android.widget.EditText\").text(\"" + q(exact) + "\")";
    }

    private boolean presentSel(String selector) {
        try {
            return !driver.findElements(AppiumBy.androidUIAutomator(selector)).isEmpty();
        } catch (WebDriverException e) {
            return false;
        }
    }

    private WebElement sel(String selector) {
        return firstEl(AppiumBy.androidUIAutomator(selector));
    }

    /** Clicks, clears, types and hides the keyboard (form fields; the IME eats the hide key). */
    protected boolean typeInto(WebElement f, String value) {
        if (f == null) return false;
        try {
            f.click();
            f.clear();
            if (!value.isEmpty()) f.sendKeys(value);
            hideKeyboard();
            pause(600);
            return true;
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** Texts of the framework / appcompat dialog's message ({@code android:id/message}). */
    public String dialogMessage() {
        return str(firstEl(AppiumBy.id("android:id/message")));
    }

    private List<String> idTexts(String fullId) {
        List<String> out = new ArrayList<>();
        try {
            for (WebElement e : driver.findElements(AppiumBy.id(fullId))) {
                String t = str(e);
                if (!t.isEmpty()) out.add(t);
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    /** A Tools-tab row label (TextView, not the search box) matching the name, case-insensitively. */
    public boolean toolRowShown(String name, Duration timeout) {
        return present(AppiumBy.androidUIAutomator("new UiSelector().className(\"android.widget.TextView\").textMatches(\""
                + rx(ci(name)) + "\")"), timeout);
    }

    // ------------------------------------------------------------ landing

    public boolean isLanding(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (TITLE_LIST.equalsIgnoreCase(toolbarTitle()) && present(text(TILES[0][0]), Duration.ZERO)) return true;
            pause(400);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** Landing → "All Purchase Orders" → the list, settled. */
    public boolean openAllPurchaseOrders() {
        return tapText(TILES[0][0]) && isList(Duration.ofSeconds(25)) && waitListSettled(Duration.ofSeconds(45));
    }

    /** Landing → "Invoices" (InvoiceListActivity). */
    public boolean openInvoicesTile() {
        return tapText(TILES[2][0]);
    }

    // ------------------------------------------------------------ list

    public boolean isList(Duration timeout) {
        return shown("tabMy", timeout);
    }

    /** Spinner gone and rows or the empty message shown. */
    public boolean waitListSettled(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        pause(800);
        while (System.currentTimeMillis() < deadline) {
            if (el("progressBar") == null && (el("recyclerPOs") != null || el("tvEmptyMessage") != null)) {
                pause(600);
                return true;
            }
            pause(500);
        }
        return false;
    }

    private static String tabId(String tab) {
        return switch (tab) {
            case "Approval Queue" -> "tabAll";
            case "My POs" -> "tabMy";
            case "My Dept" -> "tabDept";
            case "PO Drafts" -> "tabDrafts";
            case "All POs" -> "tabAllPos";
            default -> throw new IllegalArgumentException("No PO list tab \"" + tab + "\"");
        };
    }

    /** The tab's text, e.g. "My POs (3)" (plus an unread pill on the first two). */
    public String tabLabel(String tab) {
        return textOf(tabId(tab));
    }

    public boolean tabShown(String tab) {
        return el(tabId(tab)) != null;
    }

    public boolean openTab(String tab) {
        if (!tapId(tabId(tab))) return false;
        pause(900);
        return waitListSettled(Duration.ofSeconds(40));
    }

    /** "Drafts" | "Templates" sub-tab of PO Drafts (TabLayout; may render in capitals). */
    public boolean openDraftsSub(String name) {
        boolean ok = tap(AppiumBy.androidUIAutomator("new UiSelector().textMatches(\"" + rx(ci(name)) + "\")"), Duration.ofSeconds(6));
        pause(900);
        waitListSettled(Duration.ofSeconds(30));
        return ok;
    }

    /** The search box's hint while empty ("Search POs…" / "Search drafts…" / "Search templates…"). */
    public String searchHint() {
        return textOf("etSearch");
    }

    public void search(String text) {
        typeIn("etSearch", text);
        pause(1200);
    }

    public void clearSearch() {
        if (el("btnClearSearch") != null) tapId("btnClearSearch");
        else typeIn("etSearch", "");
        pause(900);
    }

    public String emptyMessage() {
        return textOf("tvEmptyMessage");
    }

    public String fabText() {
        return textOf("fabCreatePO");
    }

    public boolean tapFab() {
        return tapId("fabCreatePO");
    }

    private List<WebElement> listRows() {
        try {
            return driver.findElements(By.xpath("//*[contains(@resource-id,':id/recyclerPOs')]/*"));
        } catch (WebDriverException e) {
            return List.of();
        }
    }

    /** PO / draft rows on screen now. */
    public List<Row> rows() {
        List<Row> out = new ArrayList<>();
        for (WebElement r : listRows()) {
            String num = within(r, byId("tvPoNumber"));
            String desc = within(r, byId("tvDescription"));
            if (num.isEmpty() && desc.isEmpty()) continue;
            out.add(new Row(num, within(r, byId("tvStatus")), within(r, byId("tvVendor")), desc,
                    within(r, byId("tvAmount")), r));
        }
        return out;
    }

    private static boolean matches(Row r, String key) {
        String k = key.trim().toLowerCase();
        return r.number().equalsIgnoreCase(key.trim()) || r.description().toLowerCase().contains(k);
    }

    /** The first row whose number is {@code key} or whose description contains it, polled (null when none). */
    public Row rowWith(String key, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            for (Row r : rows()) {
                if (matches(r, key)) return r;
            }
            pause(600);
        } while (System.currentTimeMillis() < deadline);
        return null;
    }

    /** Waits until no row matches {@code key}; true when it's gone. */
    public boolean rowGone(String key, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (rows().stream().noneMatch(r -> matches(r, key))) return true;
            pause(800);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** Taps the row (re-found, the list refreshes live). */
    public boolean openRow(String key) {
        for (int i = 0; i < 3; i++) {
            Row r = rowWith(key, Duration.ofSeconds(i == 0 ? 15 : 5));
            if (r == null) return false;
            try {
                List<WebElement> d = r.el().findElements(byId("tvDescription"));
                (d.isEmpty() ? r.el() : d.get(0)).click();
                pause(1500);
                return true;
            } catch (WebDriverException stale) {
                pause(600);
            }
        }
        return false;
    }

    /** A draft row's trash ({@code btnDeleteDraft}, "Delete draft"). */
    public boolean tapDraftTrash(String key) {
        Row r = rowWith(key, Duration.ofSeconds(10));
        if (r == null) return false;
        try {
            List<WebElement> b = r.el().findElements(byId("btnDeleteDraft"));
            if (b.isEmpty()) return false;
            b.get(0).click();
            pause(1000);
            return true;
        } catch (WebDriverException e) {
            return false;
        }
    }

    // ------------------------------------------------------------ templates (Drafts → Templates)

    private WebElement templateRow(String name) {
        for (WebElement r : listRows()) {
            if (name.equals(within(r, byId("tvVendorName")))) return r;
        }
        return null;
    }

    public List<String> templateNames() {
        return texts("tvVendorName");
    }

    public boolean templateListed(String name, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (templateRow(name) != null) return true;
            pause(600);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** The template row's chip, Edit pill and Delete pill texts. */
    public List<String> templateRowTexts(String name) {
        WebElement r = templateRow(name);
        if (r == null) return List.of();
        return List.of(within(r, byId("tvVendorStatus")), within(r, byId("btnCreatePO")), within(r, byId("btnDeleteVendor")));
    }

    public boolean tapTemplateDelete(String name) {
        WebElement r = templateRow(name);
        if (r == null) return false;
        try {
            List<WebElement> b = r.findElements(byId("btnDeleteVendor"));
            if (b.isEmpty()) return false;
            b.get(0).click();
            pause(1000);
            return true;
        } catch (WebDriverException e) {
            return false;
        }
    }

    // ------------------------------------------------------------ Filters sheet

    public boolean filterShown() {
        return el("btnFilter") != null;
    }

    public boolean openFilters() {
        return tapId("btnFilter") && hasText("Refine your POs", Duration.ofSeconds(6));
    }

    public void resetFilters() {
        tapId("btnReset");
        pause(600);
    }

    // ------------------------------------------------------------ form

    public boolean isForm(String title, Duration timeout) {
        return waitToolbarTitle(title, timeout) && waitFormLoaded(timeout);
    }

    /** Template / vendors / settings loaded (spinner gone, Save bar shown). */
    public boolean waitFormLoaded(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        pause(800);
        while (System.currentTimeMillis() < deadline) {
            if (el("progressBar") == null && el("btnSave") != null) {
                pause(800);
                return true;
            }
            pause(500);
        }
        return false;
    }

    /**
     * Scrolls the form (first scrollable, its ScrollView) until a node matching the UiSelector is
     * on screen, then nudges it up from the bottom so the field under a label is visible too.
     * UiScrollable restarts from the top, so the FIRST match in the form wins.
     */
    public boolean scrollFormTo(String selector) {
        if (!presentSel(selector)) {
            try {
                driver.findElement(AppiumBy.androidUIAutomator(
                        "new UiScrollable(new UiSelector().scrollable(true).instance(0)).setMaxSearchSwipes(20)"
                                + ".scrollIntoView(" + selector + ")"));
            } catch (WebDriverException e) {
                if (!presentSel(selector)) return false;
            }
        }
        try {
            WebElement e = sel(selector);
            if (e != null) {
                Rectangle r = e.getRect();
                Dimension s = driver.manage().window().getSize();
                if (r.getY() > s.getHeight() * 0.6) {
                    swipe(s.getWidth() / 2, (int) (s.getHeight() * 0.62), s.getWidth() / 2, (int) (s.getHeight() * 0.36));
                }
            }
        } catch (WebDriverException ignored) {
        }
        return presentSel(selector);
    }

    /** The EditText right after the label that starts with {@code labelPrefix} ("QTY", "UNIT PRICE", "DEPARTMENT"). */
    public WebElement fieldAfter(String labelPrefix) {
        if (!scrollFormTo(tvStarts(labelPrefix))) return null;
        return firstEl(By.xpath("//android.widget.TextView[starts-with(@text,'" + labelPrefix
                + "')]/following-sibling::*[1]/descendant-or-self::android.widget.EditText"));
    }

    /** Same, for a label that must match exactly (e.g. "TAX", which "TAX RATE" also starts with). */
    public WebElement fieldAfterExact(String label) {
        if (!scrollFormTo(tvText(label))) return null;
        return firstEl(By.xpath("//android.widget.TextView[@text='" + label
                + "']/following-sibling::*[1]/descendant-or-self::android.widget.EditText"));
    }

    /** Is there a label starting with the prefix anywhere in the form (scrolls)? */
    public boolean labelShown(String labelPrefix) {
        return scrollFormTo(tvStarts(labelPrefix));
    }

    /** Is there an EditText showing exactly this text (or hint) anywhere in the form (scrolls)? */
    public boolean fieldWithText(String exact) {
        return scrollFormTo(etText(exact));
    }

    /** Replaces the text of the EditText currently showing {@code current} (its value, or its hint while empty). */
    /**
     * Whether a text box (an EditText, not any text) holds exactly {@code exact} within {@code wait}, scrolling the form
     * to it. 24 Nov r9, APO-09: a plain text wait passed while EDIT PO's DESCRIPTION box still read "Enter description".
     */
    public boolean fieldHolds(String exact, Duration wait) {
        long end = System.currentTimeMillis() + wait.toMillis();
        do {
            if (presentSel(etText(exact)) || scrollFormTo(etText(exact))) return true;
            pause(1000);
        } while (System.currentTimeMillis() < end);
        return false;
    }

    public boolean replaceField(String current, String value) {
        if (!scrollFormTo(etText(current))) return false;
        return typeInto(sel(etText(current)), value);
    }

    /** DEPARTMENT's value (pre-filled with the user's own department on create), "" when unset. */
    public String departmentValue() {
        scrollToTop();
        String v = str(fieldAfter("DEPARTMENT"));
        return "Select department".equals(v) ? "" : v;
    }

    /** The header DESCRIPTION ("Enter description" while empty). */
    public boolean setPoDescription(String value) {
        if (scrollFormTo(etText("Enter description"))) return typeInto(sel(etText("Enter description")), value);
        scrollToTop();
        return typeInto(fieldAfter("DESCRIPTION"), value);
    }

    // --- vendor

    public WebElement vendorField() {
        if (scrollFormTo(etText("Search vendors"))) return sel(etText("Search vendors"));
        String lab = "new UiSelector().className(\"android.widget.TextView\").textMatches(\"" + rx("VENDOR( \\*)?") + "\")";
        if (!scrollFormTo(lab)) return null;
        return firstEl(By.xpath("//android.widget.TextView[@text='VENDOR' or @text='VENDOR *']"
                + "/following-sibling::*[1]/descendant-or-self::android.widget.EditText"));
    }

    public boolean openVendorPicker() {
        WebElement f = vendorField();
        if (f == null) return false;
        try {
            f.click();
        } catch (WebDriverException e) {
            return false;
        }
        return waitPicker("Vendors", Duration.ofSeconds(10));
    }

    /** Vendor sheet → the first vendor after "+ Add New Vendor" (iOS decision: nothing is created). Returns its name, "" if none. */
    public String pickFirstVendor() {
        if (!openVendorPicker()) return "";
        pause(800);
        try {
            for (WebElement e : driver.findElements(byId("tvLabel"))) {
                String t = str(e);
                if (t.isEmpty() || t.startsWith("+ Add New Vendor")) continue;
                e.click();
                pause(2000);
                return t;
            }
        } catch (WebDriverException ignored) {
        }
        closeSheet();
        return "";
    }

    /** VENDOR ADDRESS's text: "Select a vendor first", the address, or "No address on file" ("" when the template hides it). */
    public String vendorAddress() {
        if (!scrollFormTo(tvStarts("VENDOR ADDRESS"))) return "";
        return str(firstEl(By.xpath("//android.widget.TextView[starts-with(@text,'VENDOR ADDRESS')]/following-sibling::*[1]")));
    }

    /** The "+ Create Vendor" link under the vendor field. */
    public boolean tapCreateVendorLink() {
        if (!scrollFormTo(tvText("+ Create Vendor"))) return false;
        return tapText("+ Create Vendor");
    }

    // --- pickers (SearchableBottomSheet)

    public boolean waitPicker(String title, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (title.equals(textOf("tvPickerTitle"))) return true;
            pause(300);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    public List<String> pickerLabels() {
        return texts("tvLabel");
    }

    public List<String> pickerSubtitles() {
        return texts("tvSubtitle");
    }

    /** Types into the sheet's search box (keyboard left up: hiding it could close the sheet). */
    public void pickerSearch(String text) {
        WebElement s = el("etSearch");
        if (s == null) return;
        try {
            s.click();
            s.clear();
            s.sendKeys(text);
        } catch (WebDriverException ignored) {
        }
        pause(1200);
    }

    public boolean pickerTap(String label) {
        try {
            for (WebElement e : driver.findElements(byId("tvLabel"))) {
                if (label.equals(str(e))) {
                    e.click();
                    pause(1500);
                    return true;
                }
            }
        } catch (WebDriverException ignored) {
        }
        return false;
    }

    /** First row whose label contains the text. */
    public boolean pickerTapContaining(String part) {
        try {
            for (WebElement e : driver.findElements(byId("tvLabel"))) {
                if (str(e).contains(part)) {
                    e.click();
                    pause(1500);
                    return true;
                }
            }
        } catch (WebDriverException ignored) {
        }
        return false;
    }

    /** Closes an open bottom sheet (keyboard first). */
    public void closeSheet() {
        hideKeyboard();
        back();
        if (el("tvPickerTitle") != null) back();
    }

    /** NOMINAL CODE (or a line's ACCOUNT CODE) → "Select Account Code" sheet. */
    public boolean openNominalPicker() {
        scrollToTop();
        WebElement f = fieldAfter("NOMINAL CODE");
        if (f == null) f = fieldAfter("ACCOUNT CODE");
        if (f == null && scrollFormTo(etText("Select account code"))) f = sel(etText("Select account code"));
        if (f == null) return false;
        try {
            f.click();
        } catch (WebDriverException e) {
            return false;
        }
        return waitPicker("Select Account Code", Duration.ofSeconds(10));
    }

    /** Fills CURRENCY when it's empty ("Select currency"): the sheet searched for {@code code}, first match. */
    public boolean ensureCurrency(String code) {
        if (!scrollFormTo(etText("Select currency"))) return true;
        try {
            sel(etText("Select currency")).click();
        } catch (WebDriverException | NullPointerException e) {
            return false;
        }
        if (!waitPicker("Select Currency", Duration.ofSeconds(8))) return false;
        pickerSearch(code);
        return pickerTapContaining(code);
    }

    /** Fills COMPANY when it's empty ("Select company"): the first company. */
    public boolean ensureCompany() {
        if (!scrollFormTo(etText("Select company"))) return true;
        try {
            sel(etText("Select company")).click();
        } catch (WebDriverException | NullPointerException e) {
            return false;
        }
        if (!waitPicker("Select company", Duration.ofSeconds(8))) return false;
        List<String> rows = pickerLabels();
        return !rows.isEmpty() && pickerTap(rows.get(0));
    }

    // --- line items

    /** Line 1's DESCRIPTION ("Item description" while empty). */
    public boolean setLineDescription(String value) {
        if (!scrollFormTo(etText("Item description"))) return false;
        return typeInto(sel(etText("Item description")), value);
    }

    public boolean setQty(String value) {
        return typeInto(fieldAfter("QTY"), value);
    }

    public boolean setUnitPrice(String value) {
        return typeInto(fieldAfter("UNIT PRICE"), value);
    }

    /** EXPENDITURE TYPE → "Select Expenditure Type" → Purchase / Consumables / Rent. */
    public boolean pickExpenditure(String label) {
        WebElement f = fieldAfter("EXPENDITURE TYPE");
        if (f == null) return false;
        try {
            f.click();
        } catch (WebDriverException e) {
            return false;
        }
        if (!waitPicker("Select Expenditure Type", Duration.ofSeconds(8))) return false;
        if (pickerTap(label)) return true;
        closeSheet();
        return false;
    }

    /** TAX → "Select Tax Type" sheet → "Other (enter custom rate)". */
    public boolean pickTaxOther() {
        WebElement f = fieldAfterExact("TAX");
        if (f == null) return false;
        try {
            f.click();
        } catch (WebDriverException e) {
            return false;
        }
        if (!hasText("Select Tax Type", Duration.ofSeconds(8))) return false;
        if (!tapText("Other (enter custom rate)")) {
            back();
            return false;
        }
        pause(1500);
        return true;
    }

    /** TAX RATE (editable only for "Other"). */
    public boolean setTaxRate(String value) {
        return typeInto(fieldAfter("TAX RATE"), value);
    }

    public boolean addLineItem() {
        String b = "new UiSelector().text(\"+ Add Line Item\")";
        if (!scrollFormTo(b)) return false;
        boolean ok = tap(AppiumBy.androidUIAutomator(b), Duration.ofSeconds(4));
        pause(1500);
        return ok;
    }

    public boolean lineShown(int n) {
        return scrollFormTo(tvText("Line " + n));
    }

    /** Line n's "✕" (only rendered while there is more than one line). */
    public boolean lineHasRemove(int n) {
        if (!lineShown(n)) return false;
        return firstEl(By.xpath("//android.widget.TextView[@text='Line " + n
                + "']/following-sibling::android.widget.TextView[@text='✕']")) != null;
    }

    public boolean removeLine(int n) {
        if (!lineShown(n)) return false;
        WebElement x = firstEl(By.xpath("//android.widget.TextView[@text='Line " + n
                + "']/following-sibling::android.widget.TextView[@text='✕']"));
        if (x == null) return false;
        try {
            x.click();
        } catch (WebDriverException e) {
            return false;
        }
        pause(1500);
        return true;
    }

    /** Rent adds the line's "FROM" / "TO" date pickers. */
    public boolean rentDatesShown() {
        return scrollFormTo(tvText("FROM")) && scrollFormTo(tvText("TO"));
    }

    // --- delivery address (manual fields; NEVER name / line 1 / city: those would save a shared address)

    /** The delivery email field ("Enter email…"), false when the template has none. */
    public boolean setDeliveryEmail(String value) {
        String s = "new UiSelector().className(\"android.widget.EditText\").textMatches(\"" + rx("(?i)Enter .*e-?mail.*") + "\")";
        if (!scrollFormTo(s)) return false;
        return typeInto(sel(s), value);
    }

    /** The delivery phone number ("Phone Number"), false when the template has none. */
    public boolean setDeliveryPhone(String value) {
        if (!scrollFormTo(etText("Phone Number"))) return false;
        return typeInto(sel(etText("Phone Number")), value);
    }

    // --- errors, Save, leaving

    public boolean errorsShown(Duration timeout) {
        return hasText(FIX_ERRORS, timeout);
    }

    /** "• …" lines of the error summary (scrolled to the top of the form). */
    public List<String> errorBullets() {
        List<String> out = new ArrayList<>();
        if (!scrollFormTo("new UiSelector().text(\"" + FIX_ERRORS + "\")")) return out;
        try {
            for (WebElement e : driver.findElements(By.xpath(
                    "//*[contains(@resource-id,':id/errorListContainer')]//android.widget.TextView"))) {
                String t = str(e);
                if (!t.isEmpty()) out.add(t);
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    public boolean tapSave() {
        hideKeyboard();
        return tapId("btnSave");
    }

    /** The "Save" chooser's items (appcompat setItems rows, {@code android:id/text1}). */
    public List<String> chooserItems(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            List<String> l = idTexts("android:id/text1");
            if (!l.isEmpty()) return l;
            pause(300);
        } while (System.currentTimeMillis() < deadline);
        return List.of();
    }

    public boolean choose(String item) {
        try {
            for (WebElement e : driver.findElements(AppiumBy.id("android:id/text1"))) {
                if (item.equals(str(e))) {
                    e.click();
                    pause(1200);
                    return true;
                }
            }
        } catch (WebDriverException ignored) {
        }
        return false;
    }

    /** Save → chooser → {@code item} (when the chooser has one option the app runs it at once: then nothing to pick). */
    public boolean saveAndChoose(String item) {
        if (!tapSave()) return false;
        List<String> items = chooserItems(Duration.ofSeconds(4));
        return items.isEmpty() || choose(item);
    }

    /**
     * After a Submit / Update / Save: "closed" when the form finished (another screen's title),
     * "errors: [...]" when the summary shows NEW bullets (the old summary stays up during a
     * successful re-submit, so bullets equal to {@code before} only count after 15 s), else
     * "still open: …" (a server error is a toast).
     */
    public String waitFormOutcome(Duration timeout, List<String> before) {
        long start = System.currentTimeMillis();
        long deadline = start + timeout.toMillis();
        pause(1200);
        String last = "";
        while (System.currentTimeMillis() < deadline) {
            String title = toolbarTitle();
            if (!title.isEmpty() && FORM_TITLES.stream().noneMatch(title::equalsIgnoreCase)) return "closed";
            if (hasText(FIX_ERRORS, Duration.ZERO)) {
                List<String> now = errorBullets();
                last = "errors: " + now;
                boolean fresh = before == null || before.isEmpty() || !now.equals(before);
                if ((fresh && System.currentTimeMillis() - start > 1500) || System.currentTimeMillis() - start > 15_000) return last;
            }
            pause(700);
        }
        return last.isEmpty() ? "still open: " + describeScreen() : last;
    }

    /** Back on the form: "Discard changes?" → Discard / Keep editing. Returns whether the dialog came. */
    public boolean backFromForm(boolean discard) {
        hideKeyboard();
        back();
        if (hasText("Discard changes?", Duration.ofSeconds(3))) {
            tapDialogButton(discard ? "Discard" : "Keep editing");
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------ detail

    public boolean isDetail(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (TITLE_DETAIL.equalsIgnoreCase(toolbarTitle()) && el("detailLoader") == null && !textOf("tvToolbarTitle").isEmpty()) {
                pause(600);
                return true;
            }
            pause(400);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** The detail closed (Approve / Reject / Delete finish it without a toast). */
    public boolean leftDetail(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            String t = toolbarTitle();
            if (!t.isEmpty() && !TITLE_DETAIL.equalsIgnoreCase(t)) return true;
            pause(500);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    public String detailNumber() {
        return textOf("tvToolbarTitle");
    }

    public String detailStatus() {
        return textOf("tvToolbarStatus");
    }

    /** Which of {@link #DETAIL_ACTIONS} are on screen. */
    public List<String> shownActions() {
        List<String> out = new ArrayList<>();
        for (String id : DETAIL_ACTIONS) {
            if (el(id) != null) out.add(id);
        }
        return out;
    }

    public boolean actionShown(String id) {
        return el(id) != null;
    }

    /** An info row's value ({@code rowVendor}, {@code rowRejectedBy} … → tvInfoValue). */
    public String infoValue(String rowId) {
        if (el(rowId) == null) scrollToId(rowId);
        WebElement row = el(rowId);
        if (row == null) return "";
        return within(row, byId("tvInfoValue"));
    }

    public boolean rejectionCardShown() {
        if (el("rejectionCard") == null) scrollToId("rejectionCard");
        return el("rejectionCard") != null;
    }

    /** Texts of the "Approval Chain" card ("✓" chips + approver names); empty when the card is absent. */
    public List<String> approvalChain() {
        if (el("approvalChainCard") == null) scrollToId("approvalChainCard");
        List<String> out = new ArrayList<>();
        try {
            for (WebElement e : driver.findElements(By.xpath("//*[contains(@resource-id,':id/approvalChainCard')]//android.widget.TextView"))) {
                String t = str(e);
                if (!t.isEmpty()) out.add(t);
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    /** Approve (no confirmation on Android) → the detail closes, no toast. */
    public boolean approve() {
        return tapId("btnApprove") && leftDetail(Duration.ofSeconds(40));
    }

    /** Reject → the "Reject PO" dialog with its reason box. */
    public boolean openReject() {
        return tapId("btnReject") && hasText("Reject PO", Duration.ofSeconds(6)) && dialogInput() != null;
    }

    public WebElement dialogInput() {
        return firstEl(By.className("android.widget.EditText"));
    }

    /** Types into a dialog's EditText found by its hint ("Template name", "Enter rejection reason…"), else the first EditText. */
    public boolean typeDialogInput(String hint, String value) {
        WebElement e = sel(etText(hint));
        if (e == null) e = dialogInput();
        return typeDialogInto(e, value);
    }

    public boolean typeDialogInput(String value) {
        return typeDialogInto(dialogInput(), value);
    }

    private boolean typeDialogInto(WebElement e, String value) {
        if (e == null) return false;
        try {
            e.click();
            e.clear();
            if (!value.isEmpty()) e.sendKeys(value);
            hideKeyboard();
            pause(500);
            return true;
        } catch (WebDriverException x) {
            return false;
        }
    }

    /** The dialog's positive button ({@code android:id/button1}). */
    public boolean tapPositive() {
        boolean ok = tap(AppiumBy.id("android:id/button1"), Duration.ofSeconds(4));
        pause(900);
        return ok;
    }

    /** Edit → (amend confirm for an approved PO → Yes) → "EDIT PO". */
    public boolean openEdit() {
        if (!tapId("btnEdit")) return false;
        if (hasTextContaining("Do you want to proceed?", Duration.ofSeconds(2))) tapDialogButton("Yes");
        return isForm(TITLE_EDIT, Duration.ofSeconds(40));
    }

    /** Delete → "Delete PO?" (returns its message, "" when no dialog came). */
    public String openDelete() {
        if (!tapId("btnDelete") || !hasText("Delete PO?", Duration.ofSeconds(6))) return "";
        return dialogMessage();
    }

    public boolean openHistory() {
        return tapId("btnHistory") && shown("tvHistorySubtitle", Duration.ofSeconds(10));
    }

    public String historySubtitle() {
        return textOf("tvHistorySubtitle");
    }

    /** History entries' "by …" lines (or "No history recorded yet."). */
    public List<String> historyLines() {
        waitTextGone("Loading", Duration.ofSeconds(10));
        pause(1000);
        return screenTexts().stream().filter(t -> t.startsWith("by ") || t.startsWith("No history")).toList();
    }

    public void closeHistory() {
        if (!tapId("btnHistoryClose")) back();
        pause(700);
    }
}
