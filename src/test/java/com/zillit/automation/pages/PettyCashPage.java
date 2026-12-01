package com.zillit.automation.pages;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.By;
import org.openqa.selenium.Rectangle;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tools → PETTY CASH EXPENSES (crew and approver side). Code survey of Zillit-Android
 * origin/development, 21 Nov 2026 (android-map-petty-cash.md): classic Views, no Compose.
 *
 * <ul>
 *   <li>Ids on the forms, list rows, queue tabs and the float-approval fields; the landing /
 *       sub-nav tiles, Float detail, Receipt / Batch detail, the approval action bars, Cash
 *       Extension and the settlement chips are text-only (built in code).</li>
 *   <li>Toolbar titles ({@code headerText}) are textAllCaps: compare case-insensitively.</li>
 *   <li>Back with input on either form opens "Save this …?" whose "Save" SUBMITS — this page
 *       only ever taps "Discard" ({@code android:id/button2}) or the float form's Cancel.</li>
 *   <li>Float Approve and float Override have no confirmation; batch Approve / Reject / Override
 *       open an AlertDialog.</li>
 *   <li>Receipts History, Cash Extension and the Approval Queue don't refresh on new items:
 *       re-open the section or pull to refresh.</li>
 *   <li>Money is symbol + {@code "%.2f"} in the device locale (no grouping); dates dd MMM yyyy.</li>
 * </ul>
 */
public class PettyCashPage extends IdScreenPage {

    public static final String[] TOOL_NAMES = {"Petty Cash Expenses", "Cash Expenses"};

    // ---- landing (CashExpenseLandingActivity) ----
    public static final String LANDING_TITLE = "Petty Cash Expenses";
    public static final String PETTY_CASH = "Petty Cash";
    public static final String PETTY_CASH_SUB = "Petty cash floats & claims";
    public static final String OOP = "Out of Pocket";
    public static final String OOP_SUB = "Out-of-pocket expense claims";
    public static final String QUEUE = "Approval Queue";
    public static final String QUEUE_SUB = "Batches awaiting approval sign-off";
    public static final String CODING_QUEUE = "Coding Queue";
    public static final String HISTORY = "History";

    // ---- sub-nav sections (CashExpenseSubNavActivity) ----
    public static final String FLOAT_REQUEST = "Float Request";
    public static final String CASH_EXTENSION = "Cash Extension";
    public static final String SUBMIT_RECEIPTS = "Submit Receipts";
    public static final String RECEIPTS_HISTORY = "Receipts History";
    public static final String ACTIVE_FLOATS = "Active Floats";
    public static final String TOP_UPS = "Top-Ups";
    public static final List<String> PC_SECTIONS = List.of(FLOAT_REQUEST, CASH_EXTENSION, SUBMIT_RECEIPTS, RECEIPTS_HISTORY);
    public static final List<String> OOP_SECTIONS = List.of(SUBMIT_RECEIPTS, RECEIPTS_HISTORY);
    public static final Map<String, String> SECTION_SUBTITLES = Map.of(
            FLOAT_REQUEST, "Request and track your float",
            CASH_EXTENSION, "Request a float top-up",
            SUBMIT_RECEIPTS, "Submit expense receipts",
            RECEIPTS_HISTORY, "Your submitted receipts");

    // ---- float form (FloatRequestFormActivity) — one message at a time in tvError ----
    public static final String ERR_AMOUNT = "Requested Amount must be greater than 0.";
    public static final String ERR_CURRENCY = "Currency is required";
    public static final String ERR_HOW_LONG = "Please select how long you need the float.";
    public static final String ERR_PURPOSE = "Please provide a purpose or justification.";
    public static final String ERR_COLLECT = "Collection date is required.";
    public static final String SAVE_FLOAT_PROMPT = "Save this float request?";

    // ---- claim form (SubmitClaimFormActivity) ----
    public static final String NEW_PC_CLAIM = "New Petty Cash Claim";
    public static final String NEW_OOP_CLAIM = "New Out of Pocket Claim";
    public static final String NO_ACTIVE_FLOAT = "You don't have an active float. Request and collect a float before submitting receipts.";
    public static final String ERR_RECEIPT_FIELDS = "Each receipt must have a description and amount.";
    public static final String ERR_RECEIPT_FILE = "Each receipt needs at least one attachment.";
    public static final String SAVE_CLAIM_PROMPT = "Save this claim?";
    public static final String REDUCE = "Reduce My Float";
    public static final String REIMBURSE = "Reimburse Me";
    public static final String CLOSE_THE_FLOAT = "Close the Float";
    public static final String REIMBURSE_TO_FLOAT = "Reimburse to Float";
    public static final String ADD_TO_PAYROLL = "Add to Payroll";
    public static final String SEND_TO_ACCOUNTANT = "Send to Accountant";
    public static final String BACS = "Bank Transfer (BACS)";
    public static final String BACS_DESC = "Direct to your bank · 1–3 working days";

    // ---- Cash Extension (CashExtensionFragment) ----
    public static final String TOP_UP_FAB = "＋  Request top up";
    public static final String TOP_UP_TITLE = "Request top up";
    public static final String TOP_UP_SUBMIT = "Submit request";

    // ---- approval ----
    public static final String FLOAT_REQUESTS_TAB = "Float Requests";
    public static final String RECEIPT_BATCHES_TAB = "Receipt Batches";
    public static final String REJECT_NOTICE = "Rejection details — crew member will be notified";

    public static final Pattern MONEY = Pattern.compile("\\D{0,3}\\d+[.,]\\d{2}");

    public PettyCashPage(AndroidDriver driver) {
        super(driver);
    }

    /** "£50.00" as the app prints it (device default locale, as the app does). */
    public static String money(double v) {
        return "£" + String.format("%.2f", v);
    }

    // =====================================================================================
    // landing + sub-nav
    // =====================================================================================

    /** The landing has loaded its tiles ("Petty Cash" / "Out of Pocket" always show). */
    public boolean isLanding(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (toolbarTitle().equalsIgnoreCase(LANDING_TITLE) && present(text(PETTY_CASH_SUB), Duration.ZERO)
                    && present(text(OOP_SUB), Duration.ZERO)) {
                pause(800); // role tiles (Approval Queue …) follow the metadata call
                waitNoSpinner(Duration.ofSeconds(15));
                return true;
            }
            pause(400);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** Every text of the landing's tiles (titles, subtitles, badges), top to bottom. */
    public List<String> landingTexts() {
        return textsIn("navContainer");
    }

    /** Petty Cash / Out of Pocket from the landing: waits for its section tiles. */
    public boolean openCategory(String tile) {
        if (!tapText(tile)) return false;
        String title = PETTY_CASH.equals(tile) ? PETTY_CASH : OOP;
        long deadline = System.currentTimeMillis() + 25000;
        while (System.currentTimeMillis() < deadline) {
            if (toolbarTitle().equalsIgnoreCase(title) && !textsIn("sectionListContainer").isEmpty()) return true;
            pause(500);
        }
        return false;
    }

    /** The section tiles' texts (labels, subtitles, badges, "›"). */
    public List<String> sectionTexts() {
        return textsIn("sectionListContainer");
    }

    /** Opens a section from the tile list; the toolbar then names it. */
    public boolean openSection(String label) {
        if (!present(text(label), Duration.ofSeconds(5)) || !tapText(label)) return false;
        return waitToolbarTitle(label, Duration.ofSeconds(10));
    }

    /** Back from an open section to the tile list. */
    public boolean backToSections(String categoryTitle) {
        toolbarBack();
        return waitToolbarTitle(categoryTitle, Duration.ofSeconds(8));
    }

    /** The Approval Queue tile → QueueHostActivity (Float Requests tab selected). */
    public boolean openApprovalQueue() {
        if (!tapText(QUEUE)) return false;
        return waitToolbarTitle(QUEUE, Duration.ofSeconds(15)) && shown("tabFloats", Duration.ofSeconds(10));
    }

    /** XPath predicate: the node's resource-id ends with ":id/{id}" (any app flavour). */
    private static String idIs(String id) {
        String suffix = ":id/" + id;
        return "substring(@resource-id, string-length(@resource-id) - " + (suffix.length() - 1) + ") = '" + suffix + "'";
    }

    /** Every text node (TextView or Button) under the container {@code containerId}, in tree order. */
    private List<WebElement> textNodesIn(String containerId) {
        try {
            return driver.findElements(By.xpath("//*[" + idIs(containerId) + "]//*[string-length(@text) > 0]"));
        } catch (WebDriverException e) {
            return List.of();
        }
    }

    private List<String> textsIn(String containerId) {
        List<String> out = new ArrayList<>();
        for (WebElement e : textNodesIn(containerId)) {
            try {
                String t = e.getText();
                if (t != null && !t.isBlank()) out.add(t.trim());
            } catch (WebDriverException ignored) {
            }
        }
        return out;
    }

    // =====================================================================================
    // lists (Float Request / Receipts History share fragment_cash_expense_list)
    // =====================================================================================

    /** Waits for an open list section: spinner gone, then rows or the empty state. */
    public boolean waitList(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        pause(600);
        while (System.currentTimeMillis() < deadline) {
            if (el("progressBar") == null && (el("emptyState") != null || el("tvEmpty") != null
                    || !rows("recyclerClaims").isEmpty())) return true;
            pause(500);
        }
        return false;
    }

    /** Types into the list's search box (Float Request: "Search floats…"; History: "Search claims..."). */
    public void search(String query) {
        typeIn("etSearch", query);
        pause(800);
    }

    /** Pull-to-refresh on the open list, then waits for it. */
    public void pullToRefresh() {
        pullOn("swipeRefresh");
        pause(1500);
        waitNoSpinner(Duration.ofSeconds(20));
    }

    /** A pull-to-refresh gesture that starts inside the SwipeRefreshLayout {@code id} (screen swipe as fallback). */
    private void pullOn(String id) {
        WebElement e = el(id);
        if (e == null) {
            swipeDown();
            return;
        }
        try {
            Rectangle r = e.getRect();
            int x = r.getX() + r.getWidth() / 2;
            int y0 = r.getY() + Math.min(60, r.getHeight() / 6);
            int y1 = r.getY() + Math.min(r.getHeight() - 10, Math.max(600, r.getHeight() * 2 / 3));
            swipe(x, y0, x, y1);
        } catch (WebDriverException ex) {
            swipeDown();
        }
    }

    public String emptyText() {
        return textOf("tvEmpty");
    }

    /** The RecyclerView's row views (its direct children). */
    private List<WebElement> rows(String recyclerId) {
        try {
            return driver.findElements(By.xpath("//*[" + idIs(recyclerId) + "]/*"));
        } catch (WebDriverException e) {
            return List.of();
        }
    }

    private String childText(WebElement row, String id) {
        try {
            List<WebElement> l = row.findElements(byId(id));
            if (l.isEmpty()) return "";
            String t = l.get(0).getText();
            return t == null ? "" : t.trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    private List<Map<String, String>> readRows(String recyclerId, String keyId, String... ids) {
        List<Map<String, String>> out = new ArrayList<>();
        for (WebElement r : rows(recyclerId)) {
            Map<String, String> m = new LinkedHashMap<>();
            m.put(keyId, childText(r, keyId));
            for (String id : ids) m.put(id, childText(r, id));
            if (!m.get(keyId).isEmpty()) out.add(m);
        }
        return out;
    }

    /** All rows of a lazy RecyclerView, scrolling down until nothing new shows, then back to the top. */
    private List<Map<String, String>> readRowsScrolled(String recyclerId, String keyId, int maxSwipes, String... ids) {
        Map<String, Map<String, String>> seen = new LinkedHashMap<>();
        int stable = 0;
        for (int i = 0; i <= maxSwipes && stable < 2; i++) {
            int before = seen.size();
            for (Map<String, String> m : readRows(recyclerId, keyId, ids)) seen.putIfAbsent(m.get(keyId), m);
            stable = seen.size() == before ? stable + 1 : 0;
            if (i < maxSwipes) swipeUp();
        }
        scrollToTop();
        return new ArrayList<>(seen.values());
    }

    private boolean tapRow(String recyclerId, String keyId, String contains) {
        for (int i = 0; i < 4; i++) {
            for (WebElement r : rows(recyclerId)) {
                try {
                    List<WebElement> k = r.findElements(byId(keyId));
                    if (!k.isEmpty() && String.valueOf(k.get(0).getText()).contains(contains)) {
                        k.get(0).click();
                        pause(1500);
                        return true;
                    }
                } catch (WebDriverException ignored) {
                }
            }
            swipeUp();
        }
        return false;
    }

    // ---- Float Request rows (item_float_row) ----

    private static final String[] FLOAT_ROW_IDS = {"tvUserName", "tvStatus", "tvAmount", "tvAmountLabel", "tvProgressLabel",
            "tvBalanceLabel", "tvBalanceValue", "tvSpentLabel", "tvSpentValue", "tvIssuedLabel", "tvIssuedValue",
            "tvLimitValue", "tvClosedValue", "tvSubmittedMeta"};

    /** The float rows now listed (after a search, usually one); each with "ref" parsed from "… · Float PC-0012". */
    public List<Map<String, String>> floatRows(boolean scrolled) {
        List<Map<String, String>> l = scrolled ? readRowsScrolled("recyclerClaims", "tvDeptRef", 15, FLOAT_ROW_IDS)
                : readRows("recyclerClaims", "tvDeptRef", FLOAT_ROW_IDS);
        for (Map<String, String> m : l) m.put("ref", floatRefOf(m.get("tvDeptRef")));
        return l;
    }

    /** "Art · Float PC-0012" → "PC-0012". */
    public static String floatRefOf(String deptRef) {
        Matcher m = Pattern.compile("Float\\s+#?(\\S+)\\s*$").matcher(deptRef == null ? "" : deptRef.trim());
        return m.find() ? m.group(1) : "";
    }

    /** The float row of {@code ref} (searched by its reference), or null. */
    public Map<String, String> floatRow(String ref) {
        search(ref);
        for (Map<String, String> m : floatRows(false)) if (ref.equals(m.get("ref"))) return m;
        return null;
    }

    /** Opens the Float detail of a listed float ("FLOAT #PC-0012"). */
    public boolean openFloat(String ref) {
        if (!tapRow("recyclerClaims", "tvDeptRef", "Float " + ref)) return false;
        return waitToolbarTitle("Float #" + ref, Duration.ofSeconds(15));
    }

    // ---- Float detail (FloatDetailActivity, text-only body) ----

    public String floatStatusBadge() {
        return textOf("tvStatusBadge");
    }

    /** Float detail's texts, scrolled top → bottom (waits for the /details reload first). */
    public List<String> floatDetailTexts() {
        waitNoSpinner(Duration.ofSeconds(15));
        pause(1500);
        List<String> t = screenTextsScrolled(10);
        scrollToTop();
        return t;
    }

    /**
     * The money value on the same row as {@code label}, right of it (Float detail's SUMMARY rows,
     * the claim form's close-float breakdown). Scrolls to the label first. "" when none.
     */
    public String valueRightOf(String label) {
        scrollToText(label);
        return valueRightOfShown(label);
    }

    /** {@link #valueRightOf} for a label already on screen (no scrolling). */
    public String valueRightOfShown(String label) {
        try {
            List<WebElement> all = driver.findElements(textMatches("(?s).*\\S.*"));
            for (WebElement lab : driver.findElements(text(label))) {
                Rectangle t = lab.getRect();
                int mid = t.getY() + t.getHeight() / 2;
                String best = "";
                int bestX = -1;
                for (WebElement e : all) {
                    Rectangle r = e.getRect();
                    String s = String.valueOf(e.getText()).trim();
                    if (r.getX() >= t.getX() + t.getWidth() - 2 && r.getY() <= mid && mid <= r.getY() + r.getHeight()
                            && MONEY.matcher(s).find() && r.getX() > bestX) {
                        bestX = r.getX();
                        best = s;
                    }
                }
                if (!best.isEmpty()) return best;
            }
        } catch (WebDriverException ignored) {
        }
        return "";
    }

    // =====================================================================================
    // float request form
    // =====================================================================================

    /** The sub-nav FAB ("New Float") → the form, once its "Loading…" dialog has gone. */
    public boolean openNewFloat() {
        if (!tapId("fabAction")) return false;
        return isFloatForm(Duration.ofSeconds(20));
    }

    public boolean isFloatForm(Duration timeout) {
        if (!shown("etAmount", timeout) || !shown("btnSubmit", Duration.ofSeconds(3))) return false;
        waitTextGone("Loading", Duration.ofSeconds(45));
        return true;
    }

    /** user1's department as the form shows it ("Department *" → tvDepartment). */
    public String formDepartment() {
        return textOf("tvDepartment");
    }

    /** Waits for the async Production Setup default currency ("GBP - …"); "" when none came. */
    public String waitFloatCurrency(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        String cur = "";
        do {
            cur = textOf("tvFloatCurrency");
            if (!cur.isEmpty() && !cur.equalsIgnoreCase("Select currency")) return cur;
            pause(500);
        } while (System.currentTimeMillis() < deadline);
        return "";
    }

    public void typeFloatAmount(String v) {
        typeIn("etAmount", v);
    }

    public boolean pickHowLong(String option) {
        return pickSpinner("spinnerDurationType", option);
    }

    /** Collect Date → the DatePicker (opens on today) → OK. Returns whether yesterday was disabled (null: not shown). */
    public Boolean pickCollectToday() {
        scrollToId("etCollectDate");
        if (!tapId("etCollectDate")) return null;
        Boolean yesterdayOff = null;
        if (present(AppiumBy.id("android:id/button1"), Duration.ofSeconds(5))) {
            Boolean on = dayEnabled(LocalDate.now().minusDays(1));
            yesterdayOff = on == null ? null : !on;
            tap(AppiumBy.id("android:id/button1"), Duration.ofSeconds(3));
        }
        return yesterdayOff;
    }

    /** Collect Date → the DatePicker → is yesterday disabled? → Cancel (no date set). null: yesterday not on the page. */
    public Boolean collectPickerYesterdayOff() {
        scrollToId("etCollectDate");
        if (!tapId("etCollectDate")) return null;
        if (!present(AppiumBy.id("android:id/button2"), Duration.ofSeconds(5))) return null;
        Boolean on = dayEnabled(LocalDate.now().minusDays(1));
        tap(AppiumBy.id("android:id/button2"), Duration.ofSeconds(3));
        return on == null ? null : !on;
    }

    /** The form's field labels as shown ("How long *" when the Forms Configuration requires it). */
    public List<String> floatFormLabels() {
        List<String> t = screenTextsScrolled(6);
        scrollToTop();
        return t;
    }

    /** Is a day cell of the open framework DatePicker enabled? null when that day isn't on the page. */
    private Boolean dayEnabled(LocalDate d) {
        String uk = d.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK));
        String us = d.format(DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US));
        try {
            List<WebElement> cells = driver.findElements(descMatches("(?i)(" + Pattern.quote(uk) + "|" + Pattern.quote(us) + ").*"));
            if (cells.isEmpty()) return null;
            return Boolean.parseBoolean(cells.get(0).getAttribute("enabled"));
        } catch (WebDriverException e) {
            return null;
        }
    }

    public void typePurpose(String v) {
        typeIn("etPurpose", v);
    }

    public void tapSubmitFloat() {
        hideKeyboard();
        tapId("btnSubmit");
        pause(1500);
    }

    /** The red box at the bottom of the form (not scrolled into view by the app); "" when hidden. */
    public String floatFormError() {
        scrollToId("tvError");
        return textOf("tvError");
    }

    /** After Submit: "" once the form closed (sent), else the form's message (or a timeout note). */
    public String waitFloatSent(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (el("etAmount") == null && el("btnSubmit") == null) return "";
            String err = textOf("tvError");
            if (!err.isEmpty() && "Submit Float Request".equalsIgnoreCase(textOf("btnSubmit"))) return err;
            pause(700);
        }
        String err = floatFormError();
        return err.isEmpty() ? "the form was still open after " + timeout.toSeconds() + " s" : err;
    }

    /** The float form's Cancel (finishes without a prompt; nothing sent). */
    public void cancelFloatForm() {
        tapId("btnCancel");
        pause(1200);
    }

    /** Back with input → "Save this float request?" → Discard (button2; "Save" would submit). Returns the title seen. */
    public String backFromFloatFormDiscarding() {
        back();
        String seen = hasText(SAVE_FLOAT_PROMPT, Duration.ofSeconds(4)) ? SAVE_FLOAT_PROMPT : "";
        if (!seen.isEmpty()) tap(AppiumBy.id("android:id/button2"), Duration.ofSeconds(3));
        pause(1200);
        return seen;
    }

    // =====================================================================================
    // claim form (Petty Cash / Out of Pocket)
    // =====================================================================================

    /** Submit Receipts card → "New Expense Claim" → the form (after its "Loading…" dialog). */
    public boolean openNewClaim(boolean oop) {
        if (!shown("btnLaunch", Duration.ofSeconds(10)) || !tapId("btnLaunch")) return false;
        if (!waitToolbarTitle(oop ? NEW_OOP_CLAIM : NEW_PC_CLAIM, Duration.ofSeconds(20))) return false;
        waitTextGone("Loading", Duration.ofSeconds(45));
        pause(1000);
        return true;
    }

    public boolean onClaimForm() {
        String t = toolbarTitle();
        return t.equalsIgnoreCase(NEW_PC_CLAIM) || t.equalsIgnoreCase(NEW_OOP_CLAIM);
    }

    public String claimError() {
        if (el("tvError") == null) scrollToId("tvError");
        return textOf("tvError");
    }

    public boolean claimSubmitEnabled() {
        WebElement b = el("btnSubmit");
        if (b == null) {
            scrollToId("btnSubmit");
            b = el("btnSubmit");
        }
        try {
            return b != null && b.isEnabled();
        } catch (WebDriverException e) {
            return false;
        }
    }

    /**
     * When user1 holds 2+ collected floats the form shows "Float: #PC-0012 · £50.00 · Change":
     * picks {@code ref} in "Select float". Returns the chooser line ("" when not shown).
     */
    public String chooseFloatIfAsked(String ref) {
        String line = firstTextMatching("Float: #.*· Change");
        if (line.isEmpty()) {
            scrollToId("settlementSection");
            line = firstTextMatching("Float: #.*· Change");
        }
        if (line.isEmpty()) return "";
        if (line.contains("#" + ref + " ")) return line;
        tapTextMatching("Float: #.*· Change");
        if (hasText("Select float", Duration.ofSeconds(5))) {
            try {
                for (WebElement o : driver.findElements(AppiumBy.id("android:id/text1"))) {
                    if (String.valueOf(o.getText()).startsWith("#" + ref + " ")) {
                        o.click();
                        pause(1200);
                        break;
                    }
                }
            } catch (WebDriverException ignored) {
            }
        }
        return line + " → " + firstTextMatching("Float: #.*· Change");
    }

    /** Receipt card → "Choose File" → the app's picker sheet → "Image Gallery" (in-app gallery). */
    public boolean openImageGallery() {
        scrollToId("btnUpload");
        if (!tapId("btnUpload")) return false;
        if (!hasText("Image Gallery", Duration.ofSeconds(8))) return false;
        return tapText("Image Gallery");
    }

    /**
     * In the app's gallery (Fallery): the album named {@code bucket} → its one photo → the send FAB;
     * back on the form the card reads "{file}  ·  Ready to upload". Picking one photo keeps one card.
     */
    public boolean pickBucketImage(String bucket) {
        long deadline = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < deadline && el("recyclerViewBuckets") == null && el("imageViewPhotoMedia") == null) {
            pause(500);
        }
        // Always go through the album list: a grid shown first could be another album ("All Media").
        if (el("recyclerViewBuckets") == null && el("imageViewPhotoMedia") != null) {
            back();
            shown("recyclerViewBuckets", Duration.ofSeconds(5));
        }
        if (el("recyclerViewBuckets") == null || !scrollToText(bucket) || !tapText(bucket)) return false;
        if (!shown("imageViewPhotoMedia", Duration.ofSeconds(15))) return false;
        WebElement thumb = el("imageViewPhotoMedia");
        try {
            thumb.click();
        } catch (WebDriverException e) {
            return false;
        }
        pause(800);
        if (!shown("floatingButtonSendMedia", Duration.ofSeconds(6)) || !tapId("floatingButtonSendMedia")) return false;
        return hasTextContaining("Ready to upload", Duration.ofSeconds(25));
    }

    public String receiptFileName() {
        return textOf("tvFileName");
    }

    /** DATE OF PURCHASE → DatePicker (today; future days off) → OK. */
    public boolean setPurchaseDateToday() {
        scrollToId("etDate");
        if (!tapId("etDate")) return false;
        if (!present(AppiumBy.id("android:id/button1"), Duration.ofSeconds(5))) return false;
        return tap(AppiumBy.id("android:id/button1"), Duration.ofSeconds(3));
    }

    public String purchaseDate() {
        return textOf("etDate");
    }

    public void typeReceiptAmount(String v) {
        typeIn("etAmount", v);
    }

    public void typeVendor(String v) {
        typeIn("etDescription", v);
    }

    public void typeNotes(String v) {
        typeIn("etNotes", v);
    }

    /** The primary settlement the app chose ("Reduce My Float" / "Reimburse Me"), or "". */
    public String settlement() {
        scrollToId("settlementSection");
        if (el("optionReduce") == null && el("optionReimburse") == null) scrollToId("optionReduce");
        if (el("optionReduce") != null) return REDUCE;
        if (el("optionReimburse") != null) return REIMBURSE;
        return "";
    }

    /** "£13.00 will reduce the float" (or the reimburse line). */
    public String settlementLine() {
        String r = textOf("tvReduceInfo");
        return r.isEmpty() ? textOf("tvReimburseAmount") : r;
    }

    /** "· 1 receipt". */
    public String receiptCountText() {
        scrollToId("tvReceiptCount");
        return textOf("tvReceiptCount");
    }

    /** "ALSO DO ONE OF..." → the "Close the Float" chip. */
    public boolean tapCloseTheFloat() {
        if (!scrollToText(CLOSE_THE_FLOAT)) return false;
        boolean ok = tapText(CLOSE_THE_FLOAT);
        pause(800);
        return ok;
    }

    /** The close-float breakdown card: label → value. */
    public Map<String, String> closeBreakdown() {
        Map<String, String> m = new LinkedHashMap<>();
        scrollToText("Cash to return");
        swipeUp(); // the card's last row is in view; one more swipe brings the whole card up
        if (!hasText("Current float balance", Duration.ofSeconds(1))) scrollToText("Current float balance");
        for (String l : new String[]{"Current float balance", "Minus this batch", "Minus pending batches", "Cash to return"}) {
            if (hasText(l, Duration.ofSeconds(1))) m.put(l, valueRightOfShown(l));
        }
        return m;
    }

    /** OOP: the claim currency (pre-filled with the Production Setup default, async). */
    public String waitClaimCurrency(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (el("tvClaimCurrency") == null) scrollToId("tvClaimCurrency");
            String c = textOf("tvClaimCurrency");
            if (!c.isEmpty() && !c.toLowerCase(Locale.ROOT).startsWith("select")) return c;
            pause(500);
        } while (System.currentTimeMillis() < deadline);
        return "";
    }

    /**
     * A currency field ({@code tvFloatCurrency} / {@code tvClaimCurrency}) → "Select Currency" sheet →
     * the row with {@code code} ("£ GBP - Pound Sterling").
     */
    public boolean pickCurrency(String fieldId, String code) {
        scrollToId(fieldId);
        if (!tapId(fieldId)) return false;
        if (!hasTextContaining("Currency", Duration.ofSeconds(8))) return false;
        By row = AppiumBy.androidUIAutomator("new UiSelector().className(\"android.widget.TextView\").textMatches(\""
                + rx("(?s).*\\b" + Pattern.quote(code) + "\\b.*") + "\")");
        if (!tap(row, Duration.ofSeconds(8))) {
            back();
            return false;
        }
        return true;
    }

    /** Float form: the request-cap line under the amount ("Max single request: £40" / "Amount exceeds …" / "Capped at 1× …"). */
    public String floatCapHelper() {
        if (el("tvAmountHelper") == null) scrollToId("tvAmountHelper");
        return textOf("tvAmountHelper");
    }

    /** Is "Add to Payroll" offered in the reimbursement section? */
    public boolean payrollOffered() {
        if (el("btnPayroll") == null) scrollToId("btnPayroll");
        return el("btnPayroll") != null;
    }

    /** "Add to Payroll" → its info line ("£X will be added to your next payroll run. No bank details required."). */
    public String tapPayroll() {
        scrollToId("btnPayroll");
        if (!tapId("btnPayroll")) return "";
        pause(800);
        if (el("tvPayrollInfo") == null) scrollToId("tvPayrollInfo");
        return textOf("tvPayrollInfo");
    }

    /** "ALSO DO ONE OF..." → "Reimburse to Float" → "£X will be reimbursed back to your float balance after this batch is posted." */
    public String tapReimburseToFloat() {
        if (!scrollToText(REIMBURSE_TO_FLOAT) || !tapText(REIMBURSE_TO_FLOAT)) return "";
        pause(800);
        if (el("tvTopUpDefault") == null) scrollToId("tvTopUpDefault");
        return textOf("tvTopUpDefault");
    }

    // ---- Coding Queue (coordinator; CashExpenseListActivity "coding_queue" → batch detail, coding context) ----

    /** The landing's "Coding Queue" tile → its list, loaded. */
    public boolean openCodingQueue() {
        if (!tapText(CODING_QUEUE)) return false;
        return waitToolbarTitle(CODING_QUEUE, Duration.ofSeconds(15)) && waitList(Duration.ofSeconds(30));
    }

    /** The Coding Queue's batch references (rows "#REF" or "REF"). */
    public List<String> codingRefs() {
        List<String> out = new ArrayList<>();
        for (Map<String, String> m : readRows("recyclerClaims", "tvBatchRef", CLAIM_ROW_IDS)) {
            String t = m.get("tvBatchRef").replaceFirst("^#\\s?", "");
            out.add(t.split("\\s")[0]);
        }
        return out;
    }

    /** Opens a Coding Queue batch ("#REF", editable coding cards; Save Draft / Send to Accountant). */
    public boolean openCodingBatch(String ref) {
        if (!tapRow("recyclerClaims", "tvBatchRef", ref)) return false;
        return isBatchApproval(ref, Duration.ofSeconds(20));
    }

    /** Coding card: "Cost Code *" → "Select Account Code" → the row holding {@code code}. Returns the field's text after. */
    public String pickCostCode(String code) {
        By field = AppiumBy.androidUIAutomator("new UiSelector().className(\"android.widget.EditText\").text(\"-- Select --\")");
        if (!present(field, Duration.ofSeconds(2))) {
            scrollToText("Cost Code *");
        }
        if (!tap(field, Duration.ofSeconds(4))) return "";
        if (!hasTextContaining("Account Code", Duration.ofSeconds(8))) return "";
        try {
            List<WebElement> boxes = driver.findElements(By.className("android.widget.EditText"));
            if (!boxes.isEmpty()) {
                WebElement s = boxes.get(boxes.size() - 1);
                s.click();
                s.sendKeys(code);
                hideKeyboard();
                pause(1000);
            }
        } catch (WebDriverException ignored) {
        }
        By row = AppiumBy.androidUIAutomator("new UiSelector().resourceIdMatches(\".*:id/tvLabel\").textContains(\"" + q(code) + "\")");
        if (!tap(row, Duration.ofSeconds(6))) {
            back();
            return "";
        }
        pause(800);
        return firstTextMatching("(?s).*" + Pattern.quote(code) + ".*");
    }

    /** The reimbursement line under the method buttons ("Direct to your bank · 1–3 working days"). */
    public String paymentMethodDesc() {
        scrollToId("tvPaymentMethodDesc");
        return textOf("tvPaymentMethodDesc");
    }

    /** Taps Submit for a validation check (the message shows in tvError; the app scrolls to it). */
    public void tapSubmitClaim() {
        hideKeyboard();
        scrollToId("btnSubmit");
        tapId("btnSubmit");
        pause(1500);
    }

    /**
     * Submit → files upload ("Uploading invoice…"), "Submitting…" → the form closes back to the
     * "Submit a Claim" card. Returns "" when it closed, else the form's message.
     */
    public String submitClaim(Duration timeout) {
        hideKeyboard();
        scrollToId("btnSubmit");
        if (!tapId("btnSubmit")) return "no Submit button";
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        pause(2000);
        while (System.currentTimeMillis() < deadline) {
            if (!onClaimForm() && (el("btnLaunch") != null || !toolbarTitle().isEmpty())) return "";
            String err = textOf("tvError");
            if (!err.isEmpty() && claimSubmitEnabled() && !hasTextContaining("Uploading", Duration.ZERO)
                    && !hasTextContaining("Submitting", Duration.ZERO)) return err;
            pause(1000);
        }
        return "the form was still open after " + timeout.toSeconds() + " s: " + describeScreen();
    }

    /** Back from the claim form; "Save this claim?" (when anything was typed) → Discard (button2). Returns the title seen. */
    public String leaveClaimFormDiscarding() {
        back();
        String seen = hasText(SAVE_CLAIM_PROMPT, Duration.ofSeconds(4)) ? SAVE_CLAIM_PROMPT : "";
        if (!seen.isEmpty()) tap(AppiumBy.id("android:id/button2"), Duration.ofSeconds(3));
        pause(1200);
        return seen;
    }

    // =====================================================================================
    // Receipts History (one row per receipt) + Receipt Details
    // =====================================================================================

    private static final String[] CLAIM_ROW_IDS = {"tvAmount", "tvUserDept", "tvStatus", "tvDate"};

    /** Rows whose "#REF · vendor" holds {@code query}, after searching for it; each with "ref". */
    public List<Map<String, String>> historyRows(String query) {
        search(query);
        List<Map<String, String>> out = new ArrayList<>();
        for (Map<String, String> m : readRows("recyclerClaims", "tvBatchRef", CLAIM_ROW_IDS)) {
            if (!m.get("tvBatchRef").contains(query)) continue;
            m.put("ref", batchRefOf(m.get("tvBatchRef")));
            out.add(m);
        }
        return out;
    }

    /** "#PCB-0003 · Greenfield Market · e2e Android 0007" → "PCB-0003". */
    public static String batchRefOf(String row) {
        Matcher m = Pattern.compile("^#\\s?([^\\s·]+)").matcher(row == null ? "" : row.trim());
        return m.find() ? m.group(1) : "";
    }

    public boolean openHistoryRow(String contains) {
        if (!tapRow("recyclerClaims", "tvBatchRef", contains)) return false;
        return waitToolbarTitle("Receipt Details", Duration.ofSeconds(15));
    }

    // =====================================================================================
    // Cash Extension
    // =====================================================================================

    /** Waits for Cash Extension's one-off load (no live refresh: re-open the section to reload). */
    public void waitCashExtension() {
        pause(1000);
        waitNoSpinner(Duration.ofSeconds(30));
        pause(800);
    }

    public boolean topUpFabShown() {
        return hasText(TOP_UP_FAB, Duration.ofSeconds(3));
    }

    public boolean openTopUpSheet() {
        if (!tapText(TOP_UP_FAB)) return false;
        return hasText("TOP UP AMOUNT", Duration.ofSeconds(8));
    }

    public boolean topUpSheetOpen() {
        return hasText(TOP_UP_SUBMIT, Duration.ofSeconds(2)) && hasText("TOP UP AMOUNT", Duration.ofSeconds(1));
    }

    public void tapSubmitRequest() {
        hideKeyboard();
        tapText(TOP_UP_SUBMIT);
        pause(1500);
    }

    /** TOP UP AMOUNT (hint "0.00") and REASON ("Why do you need this top up?"). */
    public boolean fillTopUp(String amount, String reason) {
        return typeInField("0.00", amount) && typeInField("Why do you need this top up?", reason);
    }

    /** After "Submit request": true once the sheet closed (the request went), within the timeout. */
    public boolean waitTopUpSheetClosed(Duration timeout) {
        return waitTextGone("TOP UP AMOUNT", timeout);
    }

    /** The top-up cards, newest first: {amount, status, date, method} read from AMOUNT / DATE / METHOD labels. */
    public List<Map<String, String>> topUpCards() {
        List<String> t = screenTexts();
        List<Map<String, String>> out = new ArrayList<>();
        for (int i = 0; i < t.size(); i++) {
            if (!"AMOUNT".equals(t.get(i)) || i + 2 >= t.size()) continue;
            Map<String, String> c = new LinkedHashMap<>();
            c.put("amount", t.get(i + 1));
            c.put("status", t.get(i + 2));
            for (int j = i + 3; j < Math.min(t.size(), i + 9); j++) {
                if ("DATE".equals(t.get(j)) && j + 1 < t.size()) c.put("date", t.get(j + 1));
                if ("METHOD".equals(t.get(j)) && j + 1 < t.size()) c.put("method", t.get(j + 1));
                if ("AMOUNT".equals(t.get(j))) break;
            }
            out.add(c);
        }
        return out;
    }

    // =====================================================================================
    // Approval Queue + approval details
    // =====================================================================================

    private static final String[] QUEUE_ROW_IDS = {"tvName", "tvDesignation", "tvStatus", "tvAmount", "tvCount"};

    public void queueTab(boolean floats) {
        tapId(floats ? "tabFloats" : "tabBatches");
        pause(1500);
        waitNoSpinner(Duration.ofSeconds(20));
    }

    /** The open tab's rows; "ref" parsed from tvRefDate ("#PC-0012 · 21 Nov 2026"). */
    public List<Map<String, String>> queueRows() {
        List<Map<String, String>> l = readRows("recyclerQueue", "tvRefDate", QUEUE_ROW_IDS);
        for (Map<String, String> m : l) m.put("ref", batchRefOf(m.get("tvRefDate")));
        return l;
    }

    /** The open tab's row of {@code ref}, waiting up to {@code timeout} (no reload), or null. */
    public Map<String, String> waitQueueRow(String ref, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            for (Map<String, String> m : queueRows()) if (ref.equals(m.get("ref"))) return m;
            pause(1500);
        } while (System.currentTimeMillis() < deadline);
        return null;
    }

    /** Pull-to-refresh, then the row (scrolling a little), or null. */
    public Map<String, String> queueRowAfterRefresh(String ref) {
        pullOn("swipeRefresh");
        pause(2000);
        waitNoSpinner(Duration.ofSeconds(20));
        for (int i = 0; i < 4; i++) {
            for (Map<String, String> m : queueRows()) if (ref.equals(m.get("ref"))) return m;
            swipeUp();
        }
        scrollToTop();
        return null;
    }

    public boolean openQueueRow(String ref) {
        return tapRow("recyclerQueue", "tvRefDate", "#" + ref + " ");
    }

    public void batchFilter(String which) {
        tapId(switch (which) {
            case "pc" -> "bFilterPC";
            case "oop" -> "bFilterOOP";
            default -> "bFilterAll";
        });
        pause(1200);
    }

    /** Float approval detail: "#PC-0012 — FLOAT REQUEST", once its action bar has painted. */
    public boolean isFloatApproval(String ref, Duration timeout) {
        if (!waitToolbarTitle("#" + ref + " — Float Request", timeout)) return false;
        waitActions(Duration.ofSeconds(15));
        return true;
    }

    /** Batch approval detail: "#PCB-0003", once its action bar has painted. */
    public boolean isBatchApproval(String ref, Duration timeout) {
        if (!waitToolbarTitle("#" + ref, timeout)) return false;
        waitActions(Duration.ofSeconds(20));
        return true;
    }

    private void waitActions(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline && actions().isEmpty()) pause(500);
        pause(800);
    }

    /** The action bar's labels ("🕐 History", "Reject", "Approve", "⚡ Override", "Approved" …). */
    public List<String> actions() {
        return textsIn("actionBar");
    }

    public boolean tapAction(String label) {
        for (WebElement e : textNodesIn("actionBar")) {
            try {
                if (label.equals(String.valueOf(e.getText()).trim())) {
                    e.click();
                    pause(1000);
                    return true;
                }
            } catch (WebDriverException ignored) {
            }
        }
        return false;
    }

    public String pendingBadge() {
        return textOf("tvPendingBadge");
    }

    /** Float approval: PURPOSE / JUSTIFICATION ({@code tvPurpose}). */
    public String floatApprovalPurpose() {
        if (el("tvPurpose") == null) scrollToId("tvPurpose");
        return textOf("tvPurpose");
    }

    /** The text right after a label in reading order (approval grids: label above its value). */
    public String textAfter(String label) {
        List<String> t = screenTexts();
        int i = t.indexOf(label);
        return i >= 0 && i + 1 < t.size() ? t.get(i + 1) : "";
    }

    /** Float approval: "Reject" → the inline panel is shown ("Rejection details — …"). */
    public boolean openRejectPanel() {
        return tapAction("Reject") && shown("rejectPanel", Duration.ofSeconds(5));
    }

    public boolean rejectPanelShown() {
        return el("rejectPanel") != null || el("etRejectReason") != null;
    }

    /** Float approval: types the reason ("" leaves it empty) → "Confirm Rejection". */
    public void confirmRejection(String reason) {
        WebElement f = el("etRejectReason");
        if (f == null) scrollToId("etRejectReason");
        typeIn("etRejectReason", reason);
        scrollToId("btnConfirmReject");
        tapId("btnConfirmReject");
        pause(2000);
    }

    /** Waits until the approval detail closed (the toolbar no longer reads {@code title}). */
    public boolean waitLeft(String title, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (!toolbarTitle().equalsIgnoreCase(title)) return true;
            pause(600);
        }
        return false;
    }

    /** Batch approval: "Approve" → "Approve Batch" / "Approve batch #…?" → Approve. Returns the dialog's message. */
    public String approveBatch() {
        if (!tapAction("Approve")) return "";
        if (!hasText("Approve Batch", Duration.ofSeconds(6))) return "";
        String msg = textOfAny("android:id/message");
        tap(AppiumBy.id("android:id/button1"), Duration.ofSeconds(3));
        pause(2500);
        return msg;
    }

    /**
     * Batch approval: "Reject" → "Reject Batch" / "Reject batch #…? The crew member will be notified."
     * + reason box → Reject. An empty reason only toasts "Reason is required" and closes the dialog.
     * Returns the dialog's message ("" when no dialog came).
     */
    public String rejectBatch(String reason) {
        if (!tapAction("Reject")) return "";
        if (!hasText("Reject Batch", Duration.ofSeconds(6))) return "";
        String msg = textOfAny("android:id/message");
        try {
            List<WebElement> boxes = driver.findElements(By.className("android.widget.EditText"));
            if (!boxes.isEmpty() && !reason.isEmpty()) {
                boxes.get(boxes.size() - 1).click();
                boxes.get(boxes.size() - 1).sendKeys(reason);
                hideKeyboard();
            }
        } catch (WebDriverException ignored) {
        }
        tap(AppiumBy.id("android:id/button1"), Duration.ofSeconds(3));
        pause(2500);
        return msg;
    }

    private String textOfAny(String fullId) {
        try {
            List<WebElement> l = driver.findElements(AppiumBy.id(fullId));
            return l.isEmpty() ? "" : String.valueOf(l.get(0).getText()).trim();
        } catch (WebDriverException e) {
            return "";
        }
    }
}
