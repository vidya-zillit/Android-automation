package com.zillit.automation.pages;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import io.appium.java_client.android.nativekey.AndroidKey;
import io.appium.java_client.android.nativekey.KeyEvent;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Purchase Order → INVOICES ({@code ui/invoice/**} on origin/development): the crew list
 * ({@code InvoiceListActivity}: Approval Queue / My Department / My Invoices, server-side search,
 * "Filter Invoices", "Upload Invoice"), the one-file upload flow (Zillit picker → Document →
 * system file picker → gallery viewer → "Uploading invoice…" → "Invoice Uploaded" → "Send to
 * Accounts" → "Against Purchase Order" → "Confirm &amp; Send" → "Creating invoice…") and the
 * detail ({@code InvoiceDetailActivity}). Everything has resource ids except the detail's badges
 * and approval chain.
 *
 * <p>Also writes the run's invoice PDFs: {@link #writePdf} makes a small valid PDF (Helvetica,
 * correct xref) so every run uploads a file the server hasn't seen (its duplicate check), and
 * {@link #pushToDevice} copies it to the device's Documents folder with adb, where it stays.
 */
public class InvoicesPage extends IdScreenPage {

    public static final String[] TOOL_NAMES = {"Invoices", "Invoice"};
    public static final String TITLE_LIST = "INVOICES";
    public static final List<String> TABS = List.of("Approval Queue", "My Department", "My Invoices");
    public static final String DEVICE_DIR = "/sdcard/Documents";

    /** One invoice row. */
    public record Row(String number, String gross, String description, String vendor, String dept, String po,
                      String approval, WebElement el) {
        public String text() {
            return String.join(" · ", number, approval, gross, description, vendor, dept, po);
        }

        @Override
        public String toString() {
            return text();
        }
    }

    public InvoicesPage(AndroidDriver driver) {
        super(driver);
    }

    private static String str(WebElement e) {
        try {
            return e == null ? "" : String.valueOf(e.getText()).trim();
        } catch (WebDriverException x) {
            return "";
        }
    }

    private WebElement firstEl(By by) {
        try {
            for (WebElement e : driver.findElements(by)) {
                if (e.isDisplayed()) return e;
            }
        } catch (WebDriverException ignored) {
        }
        return null;
    }

    private static String within(WebElement scope, By by) {
        try {
            List<WebElement> l = scope.findElements(by);
            return l.isEmpty() ? "" : str(l.get(0));
        } catch (WebDriverException e) {
            return "";
        }
    }

    public String dialogMessage() {
        return str(firstEl(AppiumBy.id("android:id/message")));
    }

    // ------------------------------------------------------------ list

    public boolean isList(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (TITLE_LIST.equalsIgnoreCase(toolbarTitle()) && el("tabMy") != null) return true;
            pause(400);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    public boolean waitSettled(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        pause(900);
        while (System.currentTimeMillis() < deadline) {
            if (el("progressBar") == null && (el("recyclerInvoices") != null || el("tvEmptyMessage") != null)) {
                pause(700);
                return true;
            }
            pause(500);
        }
        return false;
    }

    private static String tabId(String tab) {
        return switch (tab) {
            case "Approval Queue" -> "tabAll";
            case "My Department" -> "tabMyDept";
            case "My Invoices" -> "tabMy";
            default -> throw new IllegalArgumentException("No invoice tab \"" + tab + "\"");
        };
    }

    public String tabLabel(String tab) {
        return textOf(tabId(tab));
    }

    public boolean openTab(String tab) {
        if (!tapId(tabId(tab))) return false;
        pause(900);
        return waitSettled(Duration.ofSeconds(40));
    }

    public String searchHint() {
        return textOf("etSearch");
    }

    /** Server-side search (300 ms debounce): types, then waits for the list to settle. */
    public void search(String text) {
        typeIn("etSearch", text);
        pause(1500);
        waitSettled(Duration.ofSeconds(30));
    }

    public void clearSearch() {
        if (el("btnClearSearch") != null) tapId("btnClearSearch");
        else typeIn("etSearch", "");
        pause(1200);
        waitSettled(Duration.ofSeconds(30));
    }

    public String emptyMessage() {
        return textOf("tvEmptyMessage");
    }

    public String fabText() {
        return textOf("fabCreateInvoice");
    }

    public String filterLabel() {
        return textOf("btnFilter");
    }

    /** "Filter" → "Filter Invoices" sheet; returns its option labels (empty when it didn't open). */
    public List<String> openFilter() {
        if (!tapId("btnFilter") || !hasText("Filter Invoices", Duration.ofSeconds(6))) return List.of();
        List<String> out = new ArrayList<>();
        for (String id : new String[]{"labelAll", "labelPending", "labelApproved", "labelRejected"}) out.add(textOf(id));
        return out;
    }

    /** A tap on an option applies it and closes the sheet. */
    public boolean pickFilter(String optionId) {
        boolean ok = tapId(optionId);
        pause(900);
        waitSettled(Duration.ofSeconds(30));
        return ok;
    }

    public List<Row> rows() {
        List<Row> out = new ArrayList<>();
        try {
            for (WebElement r : driver.findElements(By.xpath("//*[contains(@resource-id,':id/recyclerInvoices')]/*"))) {
                String num = within(r, byId("tvInvoiceNumber"));
                String desc = within(r, byId("tvDescription"));
                if (num.isEmpty() && desc.isEmpty()) continue;
                out.add(new Row(num, within(r, byId("tvGrossAmount")), desc, within(r, byId("tvVendorName")),
                        within(r, byId("tvDepartment")), within(r, byId("tvPoBadge")), within(r, byId("tvApprovalBadge")), r));
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    private static boolean matches(Row r, String key) {
        String k = key.toLowerCase();
        return r.number().toLowerCase().contains(k) || r.description().toLowerCase().contains(k);
    }

    /** First row whose number or description contains {@code key} (null when none within the timeout). */
    public Row rowWith(String key, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            for (Row r : rows()) {
                if (matches(r, key)) return r;
            }
            pause(700);
        } while (System.currentTimeMillis() < deadline);
        return null;
    }

    public boolean rowGone(String key, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (rows().stream().noneMatch(r -> matches(r, key))) return true;
            pause(800);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    public boolean openRow(String key) {
        for (int i = 0; i < 3; i++) {
            Row r = rowWith(key, Duration.ofSeconds(i == 0 ? 15 : 5));
            if (r == null) return false;
            try {
                r.el().click();
                pause(1500);
                return isDetail(Duration.ofSeconds(40));
            } catch (WebDriverException stale) {
                pause(600);
            }
        }
        return false;
    }

    // ------------------------------------------------------------ upload flow

    /** Taps an option of the Zillit picker sheet ("Image Gallery" / "Photo" / "Document"). */
    public boolean tapPickerOption(String label) {
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline) {
            try {
                for (WebElement e : driver.findElements(byId("tvLabel"))) {
                    if (label.equalsIgnoreCase(str(e))) {
                        e.click();
                        pause(2000);
                        return true;
                    }
                }
            } catch (WebDriverException ignored) {
            }
            if (tap(text(label), Duration.ZERO)) {
                pause(1300);
                return true;
            }
            pause(400);
        }
        return false;
    }

    /** "Upload Invoice" → "Document" (the system file picker opens). */
    public boolean startDocumentPick() {
        return tapId("fabCreateInvoice") && tapPickerOption("Document");
    }

    private boolean inDocumentsUi() {
        try {
            String pkg = driver.getCurrentPackage();
            return pkg != null && pkg.contains("documentsui");
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** What the system picker showed at the last {@link #pickSystemFile} that didn't find its file ("" after a pick). */
    private String pickerSeen = "";

    public String pickerSeen() {
        return pickerSeen;
    }

    /** The picker's list entries (DocumentsUI item_root rows), by their visible names, top to bottom. */
    private static final By PICKER_NAMES = By.xpath("//*[contains(@resource-id,':id/item_root')]//*[contains(@resource-id,':id/title')]");

    private List<String> pickerNames() {
        List<String> out = new ArrayList<>();
        try {
            for (WebElement e : driver.findElements(PICKER_NAMES)) {
                String t = str(e);
                if (!t.isEmpty() && !out.contains(t)) out.add(t);
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    /** The picker's heading (its current root, e.g. "Recent" / "Downloads", and "Recent files"), for the failure text. */
    private String pickerWhere() {
        List<String> parts = new ArrayList<>();
        try {
            for (WebElement e : driver.findElements(By.xpath("//*[contains(@resource-id,':id/toolbar')]//android.widget.TextView | //*[contains(@resource-id,':id/header_title')]"))) {
                String t = str(e);
                if (!t.isEmpty() && !parts.contains(t)) parts.add(t);
            }
        } catch (WebDriverException ignored) {
        }
        return String.join(" / ", parts);
    }

    /** Waits for the picker's list to load: a row, or an empty-state message. */
    private void waitPickerList(Duration max) {
        long deadline = System.currentTimeMillis() + max.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (!pickerNames().isEmpty()) return;
            if (firstEl(By.xpath("//*[contains(@resource-id,':id/message') or @text='No items' or starts-with(@text,'No matches')]")) != null) return;
            pause(500);
        }
    }

    /**
     * Taps the list entry whose visible name is exactly {@code fileName}, scrolling the list at most 3 times. True once
     * the picker has closed with it (a tap picks it, multi-select included; a "Select" button is tapped if one shows).
     */
    private boolean tapListed(String fileName) {
        for (int pass = 0; pass < 4; pass++) {
            WebElement row = firstEl(By.xpath("//*[contains(@resource-id,':id/item_root')][.//*[contains(@resource-id,':id/title') and @text="
                    + xq(fileName) + "]]"));
            if (row != null) {
                try {
                    row.click();
                } catch (WebDriverException e) {
                    return false;
                }
                for (int i = 0; i < 10 && inDocumentsUi(); i++) {
                    pause(500);
                    if (i == 3) tap(AppiumBy.androidUIAutomator("new UiSelector().textMatches(\"(?i)(select|open|done)\").clickable(true)"), Duration.ZERO);
                }
                pause(1500);
                return !inDocumentsUi();
            }
            if (pass < 3) swipeUp();
        }
        return false;
    }

    /** An XPath string literal for {@code s} (handles a single quote). */
    private static String xq(String s) {
        return s.contains("'") ? "concat('" + s.replace("'", "', \"'\", '") + "')" : "'" + s + "'";
    }

    /**
     * In the system picker (DocumentsUI), picks {@code fileName} as the picker shows it, by its exact name:
     * <ol>
     *   <li>the list the picker opens on (Recent, where a pushed, media-scanned file is listed), once it has loaded;</li>
     *   <li>when it opened on another root (the last one used), its "Recent" root;</li>
     *   <li>else the picker's own search for the name, once.</li>
     * </ol>
     * There is one try and no loop of open, Back, open. Parent session, 24 Nov: "the android is opening file manager does
     * nothing and comes back". The old pick looked before Recent had loaded. Its fallback was the side drawer and Back,
     * which left the picker. Its search typed into nothing, because the search field isn't an EditText. On a miss, this
     * records what the picker showed ({@link #pickerSeen}), backs out of the picker once, and returns false.
     * {@code timeout} bounds the wait for the picker to open.
     */
    public boolean pickSystemFile(String fileName, Duration timeout) {
        pickerSeen = "";
        long deadline = System.currentTimeMillis() + Math.min(timeout.toMillis(), 15_000);
        while (!inDocumentsUi() && System.currentTimeMillis() < deadline) pause(500);
        if (!inDocumentsUi()) {
            pickerSeen = "the system file picker didn't open (on " + describeScreen() + ")";
            return false;
        }
        waitPickerList(Duration.ofSeconds(10));
        String where = pickerWhere();
        List<String> listed = pickerNames();
        if (tapListed(fileName)) return true;
        // Opened on another root (24 Nov, SM-A156E: "Downloads", the last one used): Recent lists the pushed file, and
        // the picker's search only looks inside the root it's on.
        String recent = "";
        if (!where.matches("(?is).*\\brecent\\b.*")) {
            if (openRecentRoot()) {
                List<String> r = pickerNames();
                recent = " · Recent listed " + r;
                if (tapListed(fileName)) return true;
            } else {
                recent = " · no \"Recent\" in its roots";
            }
        }
        List<String> found = searchPicker(fileName);
        if (found != null && tapListed(fileName)) return true;
        pickerSeen = "opened on \"" + where + "\" listing " + listed + recent
                + (found == null ? " (no search in the picker)" : " · its search for \"" + fileName + "\" listed " + found);
        System.out.println(">>> the system picker doesn't offer " + fileName + ": " + pickerSeen);
        leaveSystemPicker();
        return false;
    }

    /**
     * The picker's roots drawer ("Show roots") → "Recent". Tapping a root closes the drawer, so no Back is pressed (Back is
     * what used to leave the picker). True once the Recent list has loaded.
     */
    private boolean openRecentRoot() {
        WebElement roots = firstEl(AppiumBy.androidUIAutomator("new UiSelector().descriptionMatches(\"(?i)show roots\")"));
        if (roots == null) return false;
        try {
            roots.click();
            pause(1200);
            WebElement recent = firstEl(By.xpath("//*[contains(@resource-id,'roots_list')]//*[@text='Recent']"));
            if (recent == null) recent = firstEl(By.xpath("//*[@text='Recent'][not(contains(@class,'EditText'))]"));
            if (recent == null) return false;
            recent.click();
            pause(1200);
        } catch (WebDriverException e) {
            return false;
        }
        waitPickerList(Duration.ofSeconds(10));
        return true;
    }

    /**
     * The picker's search: the search icon, then {@code name} typed into the search field that takes focus
     * (DocumentsUI's is a SearchView's AutoCompleteTextView, not an EditText), then Enter. Returns the names it lists, or
     * null when the picker has no search.
     */
    private List<String> searchPicker(String name) {
        WebElement icon = firstEl(AppiumBy.androidUIAutomator("new UiSelector().descriptionMatches(\"(?i)search\")"));
        if (icon == null) return null;
        try {
            icon.click();
            pause(900);
            WebElement box = firstEl(By.xpath("//*[@focused='true'][contains(@class,'EditText') or contains(@class,'AutoCompleteTextView')]"));
            if (box == null) box = firstEl(By.xpath("//*[contains(@resource-id,'search_src_text')] | //android.widget.AutoCompleteTextView | //android.widget.EditText"));
            if (box == null) return null;
            box.sendKeys(name);
            driver.pressKey(new KeyEvent(AndroidKey.ENTER));
        } catch (WebDriverException e) {
            return null;
        }
        long until = System.currentTimeMillis() + 8000;
        List<String> names = pickerNames();
        while (names.stream().noneMatch(name::equals) && System.currentTimeMillis() < until) {
            pause(600);
            names = pickerNames();
        }
        return names;
    }

    /**
     * After the pick: taps the gallery viewer's send ({@code sendBtn}) when it shows, waits out
     * "Uploading invoice…" (S3 + OCR) and returns "preview" ("Invoice Uploaded"),
     * "rejected: <message>" ("File rejected"), "failed: <message>" ("Upload Failed") or
     * "timeout: <screen>".
     */
    public String uploadOutcome(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        boolean sent = false;
        while (System.currentTimeMillis() < deadline) {
            if (!sent && el("sendBtn") != null) {
                tapId("sendBtn");
                sent = true;
                pause(1500);
                continue;
            }
            if (hasText("Invoice Uploaded", Duration.ZERO)) return "preview";
            if (hasText("File rejected", Duration.ZERO)) return "rejected: " + dialogMessage();
            if (hasText("Upload Failed", Duration.ZERO)) return "failed: " + dialogMessage();
            pause(900);
        }
        return "timeout: " + describeScreen();
    }

    /** The "Invoice Uploaded" sheet's file name. */
    public String previewFileName() {
        return textOf("tvFileName");
    }

    /**
     * The "Invoice Uploaded" sheet's extracted fields (Supplier, Invoice #, Gross Amount, Invoice Date, Due Date,
     * PO Number, Currency) when the sheet shows them. On origin/development (cc3dc2a96) the extracted-data card
     * and the confidence row are {@code visibility="gone"} and never filled (InvoiceUploadPreviewSheet, user
     * 2026-07-23): the sheet confirms the file only, so this returns an empty map there.
     */
    public java.util.Map<String, String> previewFields() {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        if (el("extractedDataCard") == null) return out;
        String[][] ids = {{"Supplier", "etExtSupplier"}, {"Invoice #", "etExtInvoiceNum"}, {"Gross Amount", "etExtGross"},
                {"Invoice Date", "etExtInvoiceDate"}, {"Due Date", "etExtDueDate"}, {"PO Number", "etExtPoNumber"}, {"Currency", "etExtCurrency"}};
        for (String[] f : ids) out.put(f[0], textOf(f[1]));
        return out;
    }

    /** Backs out of the system file picker (DocumentsUI) to the app, nothing picked. */
    public void leaveSystemPicker() {
        for (int i = 0; i < 4 && inDocumentsUi(); i++) back();
    }

    public boolean tapSendToAccounts() {
        return tapId("btnSendToAccounts") && shown("rbAgainstPO", Duration.ofSeconds(10));
    }

    public boolean againstPoChecked() {
        WebElement rb = el("rbAgainstPO");
        try {
            return rb != null && "true".equals(rb.getAttribute("checked"));
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** Radio ids of the "Send to Accounts" sheet (InvoiceTypeSelectSheet): Against PO (default), Cheque, Wire. */
    public static final String AGAINST_PO = "rbAgainstPO";
    public static final String CHEQUE = "rbCheque";
    public static final String WIRE = "rbWire";

    public boolean checked(String radioId) {
        WebElement rb = el(radioId);
        try {
            return rb != null && "true".equals(rb.getAttribute("checked"));
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** Texts of the open "Send to Accounts" sheet (title, subtitle, the three options and their lines). */
    public List<String> typeSheetTexts() {
        return screenTexts();
    }

    /** "Against Purchase Order" (picked if it isn't) → "Confirm & Send" → "Creating invoice…" gone → back on the list. "" when done, else what was seen. */
    public String confirmSend() {
        return confirmSend(AGAINST_PO);
    }

    /** Picks the type (its radio; single-select is enforced by the app) → "Confirm & Send" → back on the list. "" when done. */
    public String confirmSend(String radioId) {
        if (!checked(radioId)) tapId(radioId);
        pause(500);
        if (!checked(radioId)) return "the \"" + radioId + "\" option didn't stay ticked: " + describeScreen();
        if (!tapId("btnConfirmSend")) return "no \"Confirm & Send\": " + describeScreen();
        pause(1500);
        waitTextGone("Creating invoice", Duration.ofSeconds(90));
        return isList(Duration.ofSeconds(20)) ? "" : "not back on INVOICES: " + describeScreen();
    }

    // ------------------------------------------------------------ detail

    public boolean isDetail(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (el("tvInvoiceNumber") != null && el("detailLoader") == null) {
                pause(800);
                return true;
            }
            pause(400);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    public String detailNumber() {
        return textOf("tvInvoiceNumber");
    }

    /** Status / PO badges ("Inbox", "Pending 0/1", "No PO", …). */
    public List<String> badges() {
        List<String> out = new ArrayList<>();
        try {
            for (WebElement e : driver.findElements(By.xpath("//*[contains(@resource-id,':id/badgesRow')]//android.widget.TextView"))) {
                String t = str(e);
                if (!t.isEmpty()) out.add(t);
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    public String attachmentLabel() {
        return textOf("tvAttachmentLabel");
    }

    public String attachmentHint() {
        return textOf("tvAttachmentHint");
    }

    public String payMethod() {
        if (el("tvPayMethod") == null) scrollToId("tvPayMethod");
        return textOf("tvPayMethod");
    }

    public boolean actionShown(String id) {
        return el(id) != null;
    }

    public boolean approvalChainShown() {
        return scrollToText("APPROVAL CHAIN");
    }

    public String rejectionReason() {
        if (el("tvRejectionReason") == null) scrollToId("tvRejectionReason");
        return textOf("tvRejectionReason");
    }

    public String rejectedBy() {
        if (el("tvRejectedBy") == null) scrollToId("tvRejectedBy");
        return textOf("tvRejectedBy");
    }

    /** A detail TextView's text by id (tvVendorName, tvGrossAmount, tvInvoiceDate, tvDueDate …), scrolled into view. */
    public String detailField(String id) {
        if (el(id) == null) scrollToId(id);
        return textOf(id);
    }

    /** CREATED BY (name). */
    public String createdBy() {
        if (el("tvCreatedByName") == null) scrollToId("tvCreatedByName");
        return textOf("tvCreatedByName");
    }

    /** Approve (no confirmation): toast "Invoice approved", the detail closes. */
    public boolean approve() {
        return tapId("btnApprove") && isList(Duration.ofSeconds(40));
    }

    /** Reject → "Reject Invoice" with its reason box. */
    public boolean openReject() {
        return tapId("btnReject") && hasText("Reject Invoice", Duration.ofSeconds(6)) && dialogInput() != null;
    }

    public WebElement dialogInput() {
        return firstEl(By.className("android.widget.EditText"));
    }

    public boolean typeDialogInput(String value) {
        WebElement e = dialogInput();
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

    public boolean tapPositive() {
        boolean ok = tap(AppiumBy.id("android:id/button1"), Duration.ofSeconds(4));
        pause(900);
        return ok;
    }

    /** Delete (creator, status Inbox) → "Delete Invoice" → Delete → the detail closes. Returns the dialog message ("" when none). */
    public String delete() {
        if (!tapId("btnDelete") || !hasText("Delete Invoice", Duration.ofSeconds(6))) return "";
        String msg = dialogMessage();
        tapDialogButton("Delete");
        isList(Duration.ofSeconds(40));
        return msg;
    }

    public boolean openHistory() {
        return tapId("btnHistory") && shown("tvHistorySubtitle", Duration.ofSeconds(10));
    }

    public String historySubtitle() {
        return textOf("tvHistorySubtitle");
    }

    // ------------------------------------------------------------ payment runs (PaymentRunListActivity / PaymentRunDetailActivity)

    /** One card of "Runs awaiting your approval" (item_payment_run_card). */
    public record RunCard(String number, String method, String pill, String name, String total, String count, WebElement el) {
        @Override
        public String toString() {
            return String.join(" · ", number, method, pill, name, total, count);
        }
    }

    /** The Approval Queue's "Payment Runs" button (shown to run approvers on that tab only). */
    public boolean paymentRunsButtonShown(Duration timeout) {
        return shown("btnPaymentRunsToggle", timeout);
    }

    /** "Payment Runs" → "PAYMENT RUNS" / "Runs awaiting your approval", loaded. */
    public boolean openPaymentRuns() {
        if (!tapId("btnPaymentRunsToggle")) return false;
        return waitToolbarTitle("PAYMENT RUNS", Duration.ofSeconds(20)) && waitRunsLoaded(Duration.ofSeconds(40));
    }

    public boolean waitRunsLoaded(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        pause(900);
        while (System.currentTimeMillis() < deadline) {
            if (el("progressBar") == null && (el("recyclerRuns") != null || el("emptyState") != null)) {
                pause(600);
                return true;
            }
            pause(500);
        }
        return false;
    }

    public List<RunCard> runCards() {
        List<RunCard> out = new ArrayList<>();
        try {
            for (WebElement r : driver.findElements(By.xpath("//*[contains(@resource-id,':id/recyclerRuns')]/*"))) {
                String n = within(r, byId("tvRunNumber"));
                if (n.isEmpty()) continue;
                out.add(new RunCard(n, within(r, byId("tvMethodChip")), within(r, byId("tvApprovalPill")), within(r, byId("tvRunName")),
                        within(r, byId("tvTotalAmount")), within(r, byId("tvInvoiceCount")), r));
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    public RunCard runCard(String runNo, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            for (RunCard c : runCards()) {
                if (c.number().equalsIgnoreCase(runNo)) return c;
            }
            pause(700);
        } while (System.currentTimeMillis() < deadline);
        return null;
    }

    /** Pull-to-refresh the runs list (swipeRefresh). */
    public void refreshRuns() {
        swipeDown();
        waitRunsLoaded(Duration.ofSeconds(30));
    }

    /** Taps the run's card → its detail, loaded (title = the run number). */
    public boolean openRunCard(String runNo) {
        RunCard c = runCard(runNo, Duration.ofSeconds(10));
        if (c == null) return false;
        try {
            c.el().click();
        } catch (WebDriverException e) {
            return false;
        }
        long deadline = System.currentTimeMillis() + 40_000;
        pause(1200);
        while (System.currentTimeMillis() < deadline) {
            if (el("detailLoader") == null && el("tvTierProgress") != null) {
                pause(800);
                return true;
            }
            pause(500);
        }
        return false;
    }

    public String runNumber() {
        return textOf("tvRunNumber");
    }

    /** The run's status pill ("Pending", "Ready to disburse", "Rejected", "Cancelled"). */
    public List<String> runStatus() {
        return xpathTexts("//*[contains(@resource-id,':id/statusRow')]//android.widget.TextView");
    }

    public String tierProgress() {
        return textOf("tvTierProgress");
    }

    /** The approval chain rows' texts ("Tier 1", "Awaiting your approval", "Approved by …"). */
    public List<String> runChain() {
        if (el("approvalChainContainer") == null) scrollToId("approvalChainContainer");
        return xpathTexts("//*[contains(@resource-id,':id/approvalChainContainer')]//android.widget.TextView");
    }

    /** "Invoices in this run" texts (invoice numbers, amounts, "vendor · description", the footer). */
    public List<String> runInvoices() {
        if (el("invoicesContainer") == null) scrollToId("invoicesContainer");
        return xpathTexts("//*[contains(@resource-id,':id/invoicesContainer')]//android.widget.TextView");
    }

    private List<String> xpathTexts(String xpath) {
        List<String> out = new ArrayList<>();
        try {
            for (WebElement e : driver.findElements(By.xpath(xpath))) {
                String t = str(e);
                if (!t.isEmpty()) out.add(t);
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    /** Back on "PAYMENT RUNS" (the detail finishes after Approve / Reject). */
    public boolean leftRunDetail(Duration timeout) {
        return waitToolbarTitle("PAYMENT RUNS", timeout);
    }

    /** Approve (no confirmation) → toast "Run approved" (unreadable) → the detail closes. */
    public boolean approveRun() {
        return tapId("btnApprove") && leftRunDetail(Duration.ofSeconds(40));
    }

    /** Reject → the inline form ("Reason for rejection *", the reason box, Cancel / "Reject run"). */
    public boolean openRunReject() {
        return tapId("btnReject") && shown("etRejectReason", Duration.ofSeconds(6));
    }

    public boolean runRejectFormShown() {
        return el("etRejectReason") != null && el("btnRejectSubmit") != null;
    }

    public void typeRunReason(String reason) {
        typeIn("etRejectReason", reason);
    }

    public boolean tapRejectRun() {
        boolean ok = tapId("btnRejectSubmit");
        pause(1500);
        return ok;
    }

    // ------------------------------------------------------------ the run's PDFs

    /**
     * A one-page invoice laid out like the web kit's sample invoices (zillit_web/e2e/invoices sampleFacts reads
     * those): the supplier on the first line, then clearly labelled fields — "Invoice Number:", "Invoice Date:",
     * "Due Date:" ("dd MMM yyyy", unambiguous), a DESCRIPTION / QTY / UNIT PRICE / AMOUNT table, and
     * "Net amount", "VAT @ 20%", "Gross amount" in GBP. No PO reference line (the kit's invoices have no PO).
     */
    public static List<List<String>> invoicePages(String number, String supplier, String issued, String due,
                                                  String line, double net, String runLabel) {
        double vat = Math.round(net * 20.0) / 100.0;
        String n = String.format(java.util.Locale.UK, "%.2f", net);
        String v = String.format(java.util.Locale.UK, "%.2f", vat);
        String g = String.format(java.util.Locale.UK, "%.2f", net + vat);
        return List.of(List.of(
                supplier,
                "1 Test Street, London W1A 1AA, United Kingdom",
                "accounts@example.com    VAT Registration No: GB 123 4567 89",
                "",
                "INVOICE",
                "Invoice Number: " + number,
                "Invoice Date: " + issued,
                "Due Date: " + due,
                "Currency: GBP",
                "",
                "Bill To: Account Hub Test",
                "",
                "DESCRIPTION                                   QTY    UNIT PRICE    AMOUNT",
                line + "                    1    £" + n + "    £" + n,
                "",
                "Net amount    £" + n,
                "VAT @ 20%    £" + v,
                "Gross amount    £" + g,
                "Total due: £" + g,
                "",
                "Payment terms: 30 days    " + runLabel));
    }

    /** A plain-text file (for the wrong-file-type check). */
    public static Path writeText(Path out, String text) throws IOException {
        Files.createDirectories(out.toAbsolutePath().getParent());
        Files.writeString(out, text, StandardCharsets.UTF_8);
        return out;
    }

    private static String pdfString(String s) {
        return s.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)").replace("£", "\\243")
                .replaceAll("[^\\x20-\\x7E]", "?");
    }

    /** Writes a valid multi-page PDF (Helvetica, WinAnsi, correct xref) with the lines of each page. */
    public static Path writePdf(Path out, List<List<String>> pages) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        List<Integer> offsets = new ArrayList<>();
        int n = pages.size();
        int objects = 3 + 2 * n;
        write(b, "%PDF-1.4\n%âãÏÓ\n");
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < n; i++) kids.append(4 + 2 * i).append(" 0 R ");
        offsets.add(b.size());
        write(b, "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        offsets.add(b.size());
        write(b, "2 0 obj\n<< /Type /Pages /Kids [" + kids.toString().trim() + "] /Count " + n + " >>\nendobj\n");
        offsets.add(b.size());
        write(b, "3 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>\nendobj\n");
        for (int i = 0; i < n; i++) {
            StringBuilder c = new StringBuilder("BT\n/F1 11 Tf\n15 TL\n50 790 Td\n");
            boolean first = true;
            for (String line : pages.get(i)) {
                if (first) {
                    c.append("/F1 20 Tf\n(").append(pdfString(line)).append(") Tj\n/F1 11 Tf\nT*\n");
                    first = false;
                } else {
                    c.append("(").append(pdfString(line)).append(") Tj\nT*\n");
                }
            }
            c.append("ET\n");
            byte[] content = c.toString().getBytes(StandardCharsets.ISO_8859_1);
            offsets.add(b.size());
            write(b, (4 + 2 * i) + " 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] "
                    + "/Resources << /Font << /F1 3 0 R >> >> /Contents " + (5 + 2 * i) + " 0 R >>\nendobj\n");
            offsets.add(b.size());
            write(b, (5 + 2 * i) + " 0 obj\n<< /Length " + content.length + " >>\nstream\n");
            b.write(content);
            write(b, "\nendstream\nendobj\n");
        }
        int xref = b.size();
        StringBuilder x = new StringBuilder("xref\n0 " + (objects + 1) + "\n0000000000 65535 f \n");
        for (int off : offsets) x.append(String.format("%010d 00000 n \n", off));
        x.append("trailer\n<< /Size ").append(objects + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        write(b, x.toString());
        Files.createDirectories(out.toAbsolutePath().getParent());
        Files.write(out, b.toByteArray());
        return out;
    }

    private static void write(ByteArrayOutputStream b, String s) {
        byte[] bytes = s.getBytes(StandardCharsets.ISO_8859_1);
        b.write(bytes, 0, bytes.length);
    }

    private static String adb() {
        Path p = Paths.get(System.getProperty("user.home"), "Library", "Android", "sdk", "platform-tools", "adb");
        return Files.isExecutable(p) ? p.toString() : "adb";
    }

    private static String run(List<String> cmd) throws IOException, InterruptedException {
        Process proc = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String out = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        if (!proc.waitFor(90, TimeUnit.SECONDS)) {
            proc.destroyForcibly();
            return "timed out: " + String.join(" ", cmd);
        }
        return proc.exitValue() == 0 ? "" : "exit " + proc.exitValue() + ": " + out;
    }

    /**
     * {@code adb [-s udid] push <file> /sdcard/Documents/}, then indexes it (the media-scan broadcast, and
     * MediaProvider's scan_file call for Android 11+) so the system picker lists it. {@code udid} "default" / blank = the only device. Returns "" on success, else
     * adb's words.
     */
    public static String pushToDevice(String udid, Path file) {
        List<String> base = new ArrayList<>(List.of(adb()));
        if (udid != null && !udid.isBlank() && !"default".equals(udid)) {
            base.add("-s");
            base.add(udid);
        }
        String remote = DEVICE_DIR + "/" + file.getFileName();
        try {
            List<String> push = new ArrayList<>(base);
            push.addAll(List.of("push", file.toAbsolutePath().toString(), remote));
            String err = run(push);
            if (!err.isEmpty()) return err;
            List<String> scan = new ArrayList<>(base);
            scan.addAll(List.of("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
                    "-d", "file://" + remote));
            run(scan);
            // Android 11+ no longer indexes on that broadcast, so the picker's Recent / search wouldn't list a fresh push.
            // MediaProvider's scan_file call indexes the one file at once (24 Nov, A001T, SDK 36: listed right after).
            List<String> index = new ArrayList<>(base);
            index.addAll(List.of("shell", "content", "call", "--uri", "content://media", "--method", "scan_file", "--arg", remote));
            run(index);
            return "";
        } catch (IOException e) {
            return "adb couldn't start: " + e.getMessage();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "interrupted";
        }
    }
}
