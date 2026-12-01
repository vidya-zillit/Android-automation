package com.zillit.automation.pages;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.By;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.Rectangle;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tools → DEAL MEMO, as the Android app draws it (code survey of origin/development,
 * 21 Nov 2026, android-map-deal-memo-talent.md part A).
 *
 * <ul>
 *   <li>Landing "DEAL MEMO": a menu of code-built cards (no ids), each a title + subtitle:
 *       All Deals, My Deal, Approval Queue, NDA, Notices, Deal Memo Setup. The rows appear only
 *       after {@code /metadata} and the rights entry load (≤ 10 s) — wait for a row, not the loader.
 *       A row swaps the menu for its section in the same activity; the toolbar
 *       ({@code headerText}, textAllCaps) then reads the row title in CAPITALS.</li>
 *   <li>Lists (My Deal, Approval Queue, All Deals): {@code item_deal_memo_row} with ids
 *       ({@code tvDealNumber}, {@code tvStatus}, {@code tvCrewName}, {@code tvDepartment} …).</li>
 *   <li>Deal page: native chrome with ids ({@code btnEditPersonalAction}, {@code btnAction1/2},
 *       {@code imgCustIcon} = History) around a WebView body ({@code memoWebView}) whose texts are
 *       WebView accessibility nodes (text or content-desc; CSS upper-cases some — match ignoring case).</li>
 *   <li>Complete Your Details: four steps of {@code fragment_dm_step2_crew} fields (ids). Any field
 *       change makes the app PATCH the whole deal 1.5 s later — read-only walks never type.</li>
 *   <li>Signing: the shared viewer ({@code signBtn} "Sign Document") → the e-Signature picker
 *       ("Choose signature": a saved card in {@code rowSaved}, or {@code btnCreateNew} "Draw New" →
 *       {@code cardType} "Type your signature" → {@code etTyped} → {@code btnUse}, which always saves
 *       the signature to the user's library) → the drag hint "Ok" → {@code signDocumentMatCardVw}
 *       "Sign" → {@code submitBtn} "Submit" → "Yes".</li>
 * </ul>
 */
public class DealMemoPage extends IdScreenPage {

    public static final String[] TOOL_NAMES = {"Deal Memo", "Deal Memos"};

    /** Menu rows: title → subtitle (Landing:77-113). */
    public static final Map<String, String> MENU = new LinkedHashMap<>();

    static {
        MENU.put("All Deals", "Every deal on the production");
        MENU.put("My Deal", "Your own deal memo");
        MENU.put("Approval Queue", "Deals awaiting your approval");
        MENU.put("NDA", "Non-disclosure agreements");
        MENU.put("Notices", "End-of-contract notices & deactivation");
        MENU.put("Deal Memo Setup", "Union & non-union setups, project-wide defaults");
    }

    public static final String STATUS_RX = "Draft|Issued|Awaiting Approval|Approved|Rejected|Active|Deactivated|Completed|Cancelled";
    public static final String NO_DEAL = "You don't have a deal memo yet";
    public static final String SEND = "Send for Approval";
    public static final String APPROVE = "Approve & Sign";
    public static final String SEND_BLOCKER = "Before you can send for approval";
    public static final String SIGN_BLOCKER = "Complete your details before signing";
    public static final String CYD_MISSING = "Some details are still needed";
    public static final String SEND_CONFIRM = "Send this deal memo for approval? Level-1 approvers will be notified.";

    /** Complete Your Details: the text fields of each step's card (fragment_dm_step2_crew.xml). */
    public static final List<List<String>> CYD_FIELDS = List.of(
            List.of("etFullLegalName", "etEmail", "etMobile", "etPreferredName", "etScreenCreditDesignation",
                    "etNiNumber", "etTaxCode", "etHomeAddress", "etAddressLine2", "etAddressCity", "etAddressState",
                    "etAddressPostcode"),
            List.of("etEmergencyName", "etEmergencyNumber", "etEmergencyEmail", "etEmergencyAddress"),
            List.of("etRepresentativeName", "etRepresentativeEmail", "etRepresentativePhone", "etRepresentativeAddress"),
            List.of("etBankName", "etAccountHolderName", "etAccountNumber", "etSortCode", "etIban", "etSwift"));

    /** Complete Your Details: the pickers of each step's card. */
    public static final List<List<String>> CYD_PICKERS = List.of(
            List.of("pickerGender", "pickerDob", "pickerRightToWorkStep2", "pickerAddressCountry"),
            List.of(), List.of(), List.of());

    public static final List<String> CYD_STEPS = List.of("Crew Details", "Emergency Details", "Representative Details", "Bank Details");

    public DealMemoPage(AndroidDriver driver) {
        super(driver);
    }

    /** XPath predicate on the id suffix (the package differs per flavour). */
    private static String rid(String id) {
        return "substring-after(@resource-id,':id/')='" + id + "'";
    }

    // ------------------------------------------------------------ landing (menu)

    /** The landing's menu is up: "DEAL MEMO" and the "My Deal" row (everyone has it). */
    public boolean waitMenu(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (toolbarTitle().equalsIgnoreCase("DEAL MEMO") && present(text("My Deal"), Duration.ZERO)) return true;
            pause(500);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** The menu rows on screen now (titles, in the app's order). */
    public List<String> menuRows() {
        List<String> out = new ArrayList<>();
        for (String t : MENU.keySet()) if (present(text(t), Duration.ZERO)) out.add(t);
        return out;
    }

    public boolean menuSubtitleShown(String title) {
        return present(text(MENU.get(title)), Duration.ofSeconds(2));
    }

    /** Taps a menu row and waits for its section's toolbar title. */
    public boolean openMenuRow(String title, String expectedToolbar) {
        if (!tapText(title)) return false;
        return waitToolbarTitle(expectedToolbar, Duration.ofSeconds(20));
    }

    /** Back to the menu from a section (toolbar Back, up to three times). */
    public boolean backToMenu() {
        for (int i = 0; i < 4 && !waitMenu(Duration.ofSeconds(1)); i++) toolbarBack();
        return waitMenu(Duration.ofSeconds(5));
    }

    // ------------------------------------------------------------ lists (My Deal / queue / all deals)

    /** One deal row as the list shows it. */
    public record Row(String number, String status, String crew, String designation, String department, String total) {
    }

    /** Waits for a list to settle: a row, or the empty text. True when either shows. */
    public boolean waitList(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        pause(800);
        do {
            if (el("tvStatus") != null || el("tvEmpty") != null) return true;
            pause(500);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    public String emptyText() {
        return textOf("tvEmpty");
    }

    /** The first row on screen (My Deal has one), or null. */
    public Row firstRow() {
        if (el("tvStatus") == null) return null;
        return new Row(textOf("tvDealNumber"), textOf("tvStatus"), textOf("tvCrewName"), textOf("tvCrewDesignation"),
                textOf("tvDepartment"), textOf("tvTotalValue"));
    }

    /** The row whose crew is {@code name} (and designation, when given), scrolled into view, or null. */
    public Row rowOf(String name, String designation) {
        WebElement crew = crewCell(name, designation);
        if (crew == null) return null;
        String base = "//*[" + rid("tvCrewName") + " and @text=" + xq(name) + "]/ancestor::*[.//*[" + rid("tvStatus") + "]][1]";
        return new Row(cell(base, "tvDealNumber"), cell(base, "tvStatus"), name, cell(base, "tvCrewDesignation"),
                cell(base, "tvDepartment"), cell(base, "tvTotalValue"));
    }

    private String cell(String rowXpath, String id) {
        try {
            List<WebElement> els = driver.findElements(By.xpath(rowXpath + "//*[" + rid(id) + "]"));
            return els.isEmpty() ? "" : String.valueOf(els.get(0).getText()).trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    /**
     * The crew-name cell of the row for {@code name}, scrolling down the list. With two rows of
     * that name on screen (the project has duplicate display names) the one whose designation
     * matches wins; otherwise the first (a deal's designation may be worded differently).
     */
    private WebElement crewCell(String name, String designation) {
        for (int i = 0; i < 8; i++) {
            try {
                List<WebElement> rows = driver.findElements(By.xpath("//*[" + rid("tvCrewName") + " and @text=" + xq(name)
                        + "]/ancestor::*[.//*[" + rid("tvStatus") + "]][1]"));
                WebElement first = null;
                for (WebElement row : rows) {
                    List<WebElement> crew = row.findElements(byId("tvCrewName"));
                    if (crew.isEmpty()) continue;
                    if (first == null) first = crew.get(0);
                    List<WebElement> d = row.findElements(byId("tvCrewDesignation"));
                    if (designation != null && !designation.isBlank() && !d.isEmpty()
                            && designation.equalsIgnoreCase(String.valueOf(d.get(0).getText()).trim())) {
                        return crew.get(0);
                    }
                }
                if (first != null) return first;
            } catch (WebDriverException ignored) {
            }
            swipeUp();
        }
        return null;
    }

    /** Crew names listed now (visible rows only). */
    public List<String> crewNames() {
        return texts("tvCrewName");
    }

    public List<String> statuses() {
        return texts("tvStatus");
    }

    /** Opens the row of {@code name} (or the first row when name is null) and waits for the deal page. */
    public boolean openRow(String name, String designation) {
        WebElement target = name == null ? el("tvCrewName") : crewCell(name, designation);
        if (target == null) return false;
        try {
            target.click();
        } catch (WebDriverException e) {
            return false;
        }
        return waitDealPage(Duration.ofSeconds(40));
    }

    /** Pull-to-refresh on a list. */
    public void pullToRefresh() {
        swipeDown();
        pause(1500);
    }

    // ------------------------------------------------------------ search / filter (All Deals, Approval Queue)

    public void search(String query) {
        typeIn("etSearch", query);
        pause(800);
    }

    public boolean openFilter() {
        return tapId("btnFilter") && hasText("Filter & Sort", Duration.ofSeconds(6));
    }

    /** Status chips and sort radios of the open Filter & Sort sheet. */
    public List<String> filterOptions() {
        List<String> want = List.of("All", "Drafts", "Issued to Crew", "Awaiting Approval", "Approved", "Rejected",
                "Deactivated", "Date (newest first)", "Date (oldest first)", "Crew name (A–Z)", "Day rate (high → low)",
                "Reset", "Apply");
        List<String> seen = new ArrayList<>();
        for (int pass = 0; pass < 3; pass++) {
            for (String w : want) if (!seen.contains(w) && present(text(w), Duration.ZERO)) seen.add(w);
            if (seen.size() == want.size()) break;
            swipeUp();
        }
        return seen;
    }

    /** Filter & Sort → a status chip → Apply. */
    public boolean applyStatusFilter(String chip) {
        if (!openFilter()) return false;
        if (!tapText(chip)) return false;
        scrollToText("Apply");
        return tapId("btnApply") || tapText("Apply");
    }

    /** Filter & Sort → Reset → Apply (back to every status, newest first). */
    public void resetFilter() {
        if (!openFilter()) return;
        scrollToText("Reset");
        if (!tapId("btnReset")) tapText("Reset");
        if (hasText("Apply", Duration.ofSeconds(1))) {
            if (!tapId("btnApply")) tapText("Apply");
        }
        pause(800);
    }

    /** Approval Queue bucket chips ("Pending (n)", "Approved (n)", "Rejected (n)"). */
    public List<String> bucketChips() {
        List<String> out = new ArrayList<>();
        try {
            for (WebElement e : driver.findElements(textMatches("^(Pending|Approved|Rejected) \\(\\d+\\)$"))) {
                out.add(String.valueOf(e.getText()).trim());
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    public boolean tapBucket(String bucket) {
        return tap(textMatches("^" + Pattern.quote(bucket) + " \\(\\d+\\)$"), Duration.ofSeconds(4));
    }

    /** The row History icon ({@code btnHistory}) of a crew's row → "Audit Trail". */
    public boolean openRowHistory(String name) {
        String x = name == null ? "//*[" + rid("btnHistory") + "]"
                : "//*[" + rid("tvCrewName") + " and @text=" + xq(name) + "]/ancestor::*[.//*[" + rid("btnHistory") + "]][1]//*[" + rid("btnHistory") + "]";
        try {
            List<WebElement> els = driver.findElements(By.xpath(x));
            if (els.isEmpty()) return false;
            els.get(0).click();
        } catch (WebDriverException e) {
            return false;
        }
        return hasText("Audit Trail", Duration.ofSeconds(8));
    }

    /** The open Audit Trail sheet: subtitle, entry actions, or the empty / failure text. */
    public List<String> auditTrail() {
        waitTextGone("Loading", Duration.ofSeconds(10));
        pause(1500);
        List<String> out = new ArrayList<>();
        out.add("subtitle=" + textOf("tvSubtitle"));
        out.addAll(texts("tvAction"));
        if (hasText("No history yet", Duration.ofSeconds(1))) out.add("No history yet");
        if (hasText("Couldn't load history", Duration.ofSeconds(1))) out.add("Couldn't load history");
        return out;
    }

    // ------------------------------------------------------------ deal page

    /** The deal page has loaded: its footer, the WebView body or an error. */
    public boolean waitDealPage(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (el("tvError") != null) return true;
            if (memoBody() && (el("actionFooter") != null || el("btnEditPersonalAction") != null || el("btnSignDoc") != null
                    || System.currentTimeMillis() > deadline - timeout.toMillis() / 2)) {
                pause(1200);
                return true;
            }
            pause(500);
        } while (System.currentTimeMillis() < deadline);
        return memoBody();
    }

    /**
     * The deal's WebView body: {@code memoWebView}, or any WebView — some phones expose the WebView's accessibility node
     * without its resource-id (A001T, 23 Nov: the deal page with its footer and no memoWebView id).
     */
    private boolean memoBody() {
        if (el("memoWebView") != null) return true;
        try {
            return !driver.findElements(org.openqa.selenium.By.className("android.webkit.WebView")).isEmpty();
        } catch (org.openqa.selenium.WebDriverException e) {
            return false;
        }
    }

    public String dealError() {
        return textOf("tvError");
    }

    /** Footer buttons shown now ({@code btnAction1}, {@code btnAction2} texts). */
    public List<String> footer() {
        List<String> out = new ArrayList<>();
        for (String id : new String[]{"btnAction1", "btnAction2"}) {
            String t = textOf(id);
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    /** Waits for a footer button to read {@code label} (the footer is re-wired when /metadata lands). */
    public boolean waitFooter(String label, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (footer().contains(label)) return true;
            pause(500);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** Taps the footer button reading {@code label}, after any snackbar over it has gone. */
    public boolean tapFooter(String label) {
        waitSnackbarGone(Duration.ofSeconds(5));
        for (String id : new String[]{"btnAction1", "btnAction2"}) {
            if (label.equals(textOf(id))) return tapId(id);
        }
        return false;
    }

    public boolean completeYourDetailsShown() {
        return shown("btnEditPersonalAction", Duration.ofSeconds(2));
    }

    public boolean historyIconShown() {
        return el("imgCustIcon") != null || present(desc("History"), Duration.ofMillis(500));
    }

    /** The deal-page History icon (toolbar) → "Audit Trail". */
    public boolean openPageHistory() {
        if (!tapId("imgCustIcon") && !tapDesc("History")) return false;
        return hasText("Audit Trail", Duration.ofSeconds(8));
    }

    /** The newest snackbar text ("" when none within the timeout). */
    public String snackbar(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            String t = textOf("snackbar_text");
            if (!t.isEmpty()) return t;
            pause(300);
        } while (System.currentTimeMillis() < deadline);
        return "";
    }

    /** Waits until a snackbar shows {@code part} (True) within the timeout. */
    public boolean waitSnackbar(String part, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (textOf("snackbar_text").contains(part)) return true;
            pause(300);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    public void waitSnackbarGone(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline && el("snackbar_text") != null) pause(400);
    }

    /** A WebView text (text or content-desc, any case) somewhere down the deal body. */
    public boolean webTextShown(String regex, int maxSwipes) {
        By t = textMatches("(?is).*" + regex + ".*");
        By d = descMatches("(?is).*" + regex + ".*");
        for (int i = 0; i <= maxSwipes; i++) {
            if (present(t, Duration.ofMillis(300)) || present(d, Duration.ZERO)) return true;
            swipeUp();
        }
        return false;
    }

    /** Taps a WebView node (text or content-desc, any case) after scrolling to it. */
    public boolean tapWebText(String regex, int maxSwipes) {
        By t = textMatches("(?is)" + regex);
        By d = descMatches("(?is)" + regex);
        for (int i = 0; i <= maxSwipes; i++) {
            pause(1000); // the JS bridge wires taps a moment after the text shows (Detail:1277)
            if (tap(t, Duration.ofMillis(300)) || tap(d, Duration.ZERO)) return true;
            swipeUp();
        }
        return false;
    }

    // ------------------------------------------------------------ dialogs

    /** The AlertDialog's title and message ("" when no dialog shows within the timeout). */
    public String dialogText(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            String title = firstById("android:id/alertTitle");
            if (title.isEmpty()) title = textOf("alertTitle"); // AppCompat's own id
            String msg = firstById("android:id/message");
            if (!title.isEmpty() || !msg.isEmpty()) return (title + "\n" + msg).trim();
            pause(300);
        } while (System.currentTimeMillis() < deadline);
        return "";
    }

    private String firstById(String fullId) {
        try {
            List<WebElement> els = driver.findElements(AppiumBy.id(fullId));
            return els.isEmpty() ? "" : String.valueOf(els.get(0).getText()).trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    // ------------------------------------------------------------ crew Reject sheet (looked at, never confirmed)

    public boolean openRejectSheet() {
        return tapFooter("Reject") && hasText("Reject Deal Memo", Duration.ofSeconds(6));
    }

    /** "Reject Deal" with a blank reason: the sheet stays and the field shows its error. */
    public boolean blankRejectRefused() {
        typeIn("etReason", "");
        tapId("btnConfirm");
        pause(800);
        boolean error = el("textinput_error") != null;
        return error && el("btnConfirm") != null;
    }

    public boolean cancelRejectSheet() {
        tapId("btnCancel");
        pause(800);
        return el("btnConfirm") == null;
    }

    // ------------------------------------------------------------ Complete Your Details

    public boolean openCompleteYourDetails() {
        if (!tapId("btnEditPersonalAction")) return false;
        if (!waitToolbarTitle("COMPLETE YOUR DETAILS", Duration.ofSeconds(15))) return false;
        long deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            WebElement next = el("btnNext");
            try {
                if (next != null && next.isEnabled() && el("progressBar") == null) return true;
            } catch (WebDriverException ignored) {
            }
            pause(500);
        }
        return false;
    }

    public String stepCount() {
        return textOf("tvStepCount");
    }

    public String stepTitle() {
        return textOf("tvStepTitle");
    }

    public String nextLabel() {
        return textOf("btnNext");
    }

    public boolean cydNext() {
        String before = stepTitle();
        if (!tapId("btnNext")) return false;
        long deadline = System.currentTimeMillis() + 6000;
        while (System.currentTimeMillis() < deadline && stepTitle().equals(before)) pause(300);
        pause(800);
        return true;
    }

    public void cydBack() {
        tapId("btnBack");
        pause(900);
    }

    /** The red-starred labels of the current step (scrolled through). */
    public List<String> starredLabels() {
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < 6; i++) {
            int before = seen.size();
            try {
                for (WebElement e : driver.findElements(textMatches("(?s).*\\S\\s*\\*\\s*$"))) {
                    seen.add(String.valueOf(e.getText()).trim());
                }
            } catch (WebDriverException ignored) {
            }
            if (i > 0 && seen.size() == before) break;
            swipeUp();
        }
        scrollToTop();
        return new ArrayList<>(seen);
    }

    /** True when the field (EditText or picker TextView) shows nothing but its hint / placeholder. */
    private boolean isEmpty(WebElement f) {
        try {
            String t = String.valueOf(f.getText()).trim();
            String hint = String.valueOf(f.getAttribute("hint")).trim();
            if (t.isEmpty() || "null".equals(t)) return true;
            if (!hint.isEmpty() && !"null".equals(hint) && t.equals(hint)) return true;
            return t.startsWith("Tap to pick") || t.matches("(?i)select( .*)?…?") || t.equals("—");
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** The label TextView in front of a field (its own row, or its row's container). */
    private String labelOf(String id) {
        for (String x : new String[]{
                "//*[" + rid(id) + "]/preceding-sibling::android.widget.TextView[1]",
                "//*[" + rid(id) + "]/parent::*/preceding-sibling::android.widget.TextView[1]"}) {
            try {
                List<WebElement> els = driver.findElements(By.xpath(x));
                if (!els.isEmpty()) {
                    String t = String.valueOf(els.get(0).getText()).trim();
                    if (!t.isEmpty() && !t.endsWith("Error") && !t.matches("(?i).*(required|invalid|enter a).*")) return t;
                }
            } catch (WebDriverException ignored) {
            }
        }
        return id;
    }

    /** A field the step scan found: its id, label (as shown, star included) and element. */
    private record Field(String id, String label, WebElement el, boolean picker) {
    }

    /**
     * Walks the current step top → bottom once and hands each of its fields to {@code onField}
     * when the field sits in the middle band of the screen (so its label above it is in view
     * too). Hidden fields (e.g. UK-only ones) simply never show. Ends back at the top.
     */
    private void scanStep(int step, java.util.function.Consumer<Field> onField) {
        List<String> ids = new ArrayList<>(CYD_FIELDS.get(step));
        List<String> pickers = CYD_PICKERS.get(step);
        ids.addAll(pickers);
        java.util.Set<String> seen = new java.util.HashSet<>();
        scrollToTop();
        int h = driver.manage().window().getSize().getHeight();
        int stable = 0;
        // "Stable" (no new field for two passes) counts only once a field has been seen: a step whose intro pushes every
        // field below the band read nothing in its first passes and stopped (24 Nov: Emergency / Bank Details filled
        // nothing, so Send for Approval still wanted the emergency contact and bank details).
        for (int pass = 0; pass < 16 && stable < 2 && seen.size() < ids.size(); pass++) {
            int before = seen.size();
            for (String id : ids) {
                if (seen.contains(id)) continue;
                WebElement e = el(id);
                if (e == null) continue;
                try {
                    int y = e.getRect().getY();
                    if (y < h * 0.15 || y > h * 0.85) continue;
                } catch (WebDriverException x) {
                    continue;
                }
                seen.add(id);
                onField.accept(new Field(id, labelOf(id), e, pickers.contains(id)));
            }
            stable = seen.size() == before && (!seen.isEmpty() || pass >= 6) ? stable + 1 : 0;
            if (seen.size() < ids.size()) nudgeUp();
        }
        scrollToTop();
    }

    /** The starred fields of the current step still empty (label texts, star stripped). Reads only. */
    public List<String> emptyStarred(int step) {
        List<String> out = new ArrayList<>();
        scanStep(step, f -> {
            if (f.label().trim().endsWith("*") && isEmpty(f.el())) out.add(f.label().replaceAll("\\s*\\*\\s*$", ""));
        });
        return out;
    }

    /**
     * Gives every starred, empty field of the current step a test value (the iOS kit's values,
     * from the web kit's fillCrewDetails). Pickers: a date gets today, a list its first option
     * (United Kingdom for a country). Returns the labels filled. Each change autosaves the deal.
     */
    /**
     * Fields Send for Approval asks for whether or not their label shows a star (24 Nov: "Emergency contact name / number /
     * email", "Bank name", "Account holder name" while Bank Details reads "Optional … Leave blank to skip").
     */
    static final java.util.Set<String> MUST_FILL = java.util.Set.of(
            "etEmergencyName", "etEmergencyNumber", "etEmergencyEmail", "etBankName", "etAccountHolderName",
            "etAccountNumber", "etIban"); // 24 Nov, Time Card's deal: "Account number", "IBAN" were then asked for too

    public List<String> fillEmptyStarred(int step) {
        List<String> filled = new ArrayList<>();
        List<String> seenIds = new ArrayList<>();
        scanStep(step, f -> {
            seenIds.add(f.id() + (isEmpty(f.el()) ? "(empty)" : ""));
            if (!(f.label().trim().endsWith("*") || MUST_FILL.contains(f.id())) || !isEmpty(f.el())) return;
            String clean = f.label().replaceAll("\\s*\\*\\s*$", "");
            if (f.picker()) {
                if (pickFirst(f.id(), clean)) filled.add(clean + " (picked)");
                return;
            }
            String hint = "";
            try {
                hint = String.valueOf(f.el().getAttribute("hint"));
                f.el().click();
                f.el().clear();
                f.el().sendKeys(valueFor(clean + " " + hint, clean));
                hideKeyboard();
                pause(900);
                filled.add(clean);
            } catch (WebDriverException e) {
                typeIn(f.id(), valueFor(clean + " " + hint, clean));
                filled.add(clean);
            }
        });
        if (filled.isEmpty()) System.out.println(">>> " + CYD_STEPS.get(step) + ": nothing to fill; fields seen " + seenIds);
        return filled;
    }

    // ------------------------------------------------------------ UK PAYE declarations + passport (step 1)

    public static final String UK_ROUTE = "Does the crew member have a P45 from their previous job?";
    public static final String UK_STARTER = "Starter statement (choose one)";
    public static final String UK_SL = "Student Loan";
    public static final String UK_PG = "Postgraduate Loan";
    public static final String UK_SL_Q1 = "1  1. I have a Student Loan which is not fully repaid";
    public static final String UK_SL_Q2 = "2  2. I am repaying my Loan direct to the Student Loans Company by direct debit";

    /** Brings the first node whose text starts with {@code prefix} into the upper half of the screen. */
    private boolean bringUp(String prefix) {
        By by = By.xpath("//*[starts-with(@text," + xq(prefix) + ")]");
        if (!present(by, Duration.ofMillis(300))) {
            scrollToTop();
            boolean found = false;
            for (int i = 0; i < 12 && !found; i++) {
                nudgeUp();
                found = present(by, Duration.ofMillis(300));
            }
            if (!found) return false;
        }
        int h = driver.manage().window().getSize().getHeight();
        Rectangle r = rectOf(by);
        if (r != null && r.getY() > h * 0.5) nudgeUp();
        return present(by, Duration.ofMillis(300));
    }

    /**
     * The question under the label still shows its "Required" line (two siblings on; the line is
     * GONE once answered). Read with off-screen nodes included, so a tall question still counts.
     */
    private boolean requiredUnder(String labelPrefix) {
        try {
            driver.setSetting("allowInvisibleElements", true);
        } catch (WebDriverException ignored) {
        }
        try {
            return !driver.findElements(By.xpath("//*[starts-with(@text," + xq(labelPrefix)
                    + ")]/following-sibling::*[2][starts-with(@text,'Required')]")).isEmpty();
        } catch (WebDriverException e) {
            return false;
        } finally {
            try {
                driver.setSetting("allowInvisibleElements", false);
            } catch (WebDriverException ignored) {
            }
        }
    }

    /** Is the UK PAYE block (the crew's HMRC questions) on this step? */
    public boolean ukPayeShown() {
        boolean shown = bringUp(UK_ROUTE);
        scrollToTop();
        return shown;
    }

    /** The UK PAYE questions still unanswered on step 1 (reads only). */
    public List<String> ukPayeMissing() {
        List<String> out = new ArrayList<>();
        if (!bringUp(UK_ROUTE)) return out;
        if (requiredUnder(UK_ROUTE)) out.add("P45 or starter statement");
        if (requiredUnder(UK_STARTER)) out.add("Starter statement");
        if (requiredUnder(UK_SL)) out.add("Student loan declaration");
        if (requiredUnder(UK_PG)) out.add("Postgraduate loan declaration");
        scrollToTop();
        return out;
    }

    private boolean tapXpath(String x) {
        try {
            List<WebElement> els = driver.findElements(By.xpath(x));
            if (els.isEmpty()) return false;
            els.get(0).click();
            pause(900);
            return true;
        } catch (WebDriverException e) {
            return false;
        }
    }

    /**
     * Answers the UK PAYE questions still showing "Required" on step 1, as the web kit's
     * fillCrewDetails does (each question's first choice): no P45 → "No — use the starter
     * checklist" → the first starter statement (A); Student Loan 1 "Yes" → 2 "Yes" (repaying
     * the SLC direct); Postgraduate Loan → statement 1. Returns what it answered.
     */
    public List<String> answerUkPaye() {
        List<String> out = new ArrayList<>();
        if (!bringUp(UK_ROUTE)) return out;
        if (requiredUnder(UK_ROUTE) && tapXpath("//*[@text='No — use the starter checklist']")) {
            out.add("HMRC: No — use the starter checklist");
        }
        pause(800);
        if (requiredUnder(UK_STARTER) && bringUp(UK_STARTER)) {
            String x = "//*[starts-with(@text," + xq(UK_STARTER) + ")]/following-sibling::*[1]//android.widget.TextView[starts-with(@text,'○')]";
            String first = "";
            try {
                List<WebElement> els = driver.findElements(By.xpath(x));
                if (!els.isEmpty()) first = String.valueOf(els.get(0).getText()).replace("○", "").trim();
            } catch (WebDriverException ignored) {
            }
            if (tapXpath(x)) out.add("Starter statement: " + first);
        }
        // Student Loan: question 1 "No" (no loan), which answers the declaration in one tap (DMUkPayrollSection: No → answered).
        // The web kit's "Yes / Yes" never stuck on Android (24 Nov, ADM-06 twice: "Student loan declaration" still empty after
        // Save Details), and its "Required" line shows only after a save attempt, so it can't be told answered or not.
        if (bringUp(UK_SL_Q1) && tapXpath("//*[@text=" + xq(UK_SL_Q1) + "]/following-sibling::*[1]//*[@text='No']")) {
            out.add("Student Loan 1: No");
        }
        if (requiredUnder(UK_PG) && bringUp(UK_PG)) {
            String x = "//*[starts-with(@text," + xq(UK_PG) + ")]/following-sibling::*[1]//android.widget.TextView[starts-with(@text,'○')]";
            if (tapXpath(x)) out.add("Postgraduate Loan: statement 1");
        }
        scrollToTop();
        return out;
    }

    /**
     * The HMRC starter checklist and the Postgraduate Loan question, answered whatever "Required" markers show. Save
     * Details refuses "Starter statement" / "Postgraduate loan declaration" until they are answered
     * (DealMemoWizardViewModel: uk_starter_statement set, uk_pg_loan_answered = "true").
     * <ul>
     *   <li>the route: "No — use the starter checklist";</li>
     *   <li>the first starter card "○ Statement …" (the card reads "● …" once chosen);</li>
     *   <li>Postgraduate Loan: card "○ 1" (any tap on a card answers the question, DMUkPayrollSection.buildPgLoan).</li>
     * </ul>
     * Each part is looked for on its own, with a deeper scan than {@link #bringUp}: answering the questions above
     * lengthens the step (24 Nov, ADM-06 on the A001T: neither got answered). Each tap is checked by the card's "●"; a tap
     * on the card's row is tried, then one at the title's position. Safe on a step without the block (it reports nothing).
     * Returns what it answered or found.
     */
    public List<String> answerStarterChecklist() {
        List<String> out = new ArrayList<>();
        if (seek("No — use the starter checklist") && !seen("//android.widget.TextView[starts-with(@text,'● Statement') or starts-with(@text,'○ Statement')]")) {
            if (tapXpath("//*[@text='No — use the starter checklist']")) out.add("HMRC: No — use the starter checklist");
            pause(900);
        }
        if (seek("● Statement")) {
            out.add("Starter statement: already chosen");
        } else if (seek("○ Statement")) {
            String title = "//android.widget.TextView[starts-with(@text,'○ Statement')]";
            String name = textAt(title).replace("○", "").trim();
            boolean ok = chooseCard(title, "//android.widget.TextView[starts-with(@text,'● Statement')]");
            out.add("Starter statement: " + (ok ? name : "NOT chosen (" + name + ")"));
        }
        // Student Loan: answered by "Yes / Yes" (answerUkPaye, the web kit's choice) or "No"; when its "Required" line is
        // still there (24 Nov, ADM-06: Yes / Yes didn't register and Save Details then left "Student loan declaration"
        // empty), question 1's "No" (no loan) answers it in one tap.
        if (requiredUnder(UK_SL) && seek(UK_SL_Q1)
                && tapXpath("//*[@text=" + xq(UK_SL_Q1) + "]/following-sibling::*[1]//*[@text='No']")) {
            pause(800);
            out.add("Student Loan 1: No" + (requiredUnder(UK_SL) ? " (still Required)" : ""));
        }
        if (seek(UK_PG)) {
            String after = "[preceding::*[starts-with(@text," + xq(UK_PG) + ")]]";
            String chosen = "//android.widget.TextView[starts-with(@text,'● ')]" + after;
            if (seen(chosen)) {
                out.add("Postgraduate Loan: already answered");
            } else if (seek("○ 1")) {
                boolean ok = chooseCard("//android.widget.TextView[@text='○ 1']" + after, chosen);
                out.add("Postgraduate Loan: " + (ok ? "statement 1" : "statement 1 NOT ticked"));
            }
        }
        scrollToTop();
        return out;
    }

    /** Scrolls the step from the top until a node whose text starts with {@code prefix} shows (up to 24 nudges). */
    private boolean seek(String prefix) {
        By by = By.xpath("//*[starts-with(@text," + xq(prefix) + ")]");
        if (present(by, Duration.ofMillis(300))) return true;
        scrollToTop();
        for (int i = 0; i < 24; i++) {
            nudgeUp();
            if (present(by, Duration.ofMillis(250))) {
                int h = driver.manage().window().getSize().getHeight();
                Rectangle r = rectOf(by);
                if (r != null && r.getY() > h * 0.6) nudgeUp();
                return present(by, Duration.ofMillis(300));
            }
        }
        return false;
    }

    private boolean seen(String xpath) {
        return present(By.xpath(xpath), Duration.ofMillis(300));
    }

    private String textAt(String xpath) {
        try {
            List<WebElement> els = driver.findElements(By.xpath(xpath));
            return els.isEmpty() ? "" : String.valueOf(els.get(0).getText());
        } catch (WebDriverException e) {
            return "";
        }
    }

    /** Taps a choice card (its clickable row, then the title's position) until {@code selected} shows. */
    private boolean chooseCard(String titleXpath, String selectedXpath) {
        if (tapXpath(titleXpath + "/ancestor::*[@clickable='true'][1]") && seen(selectedXpath)) return true;
        Rectangle r = rectOf(By.xpath(titleXpath));
        if (r != null) {
            tapAt(r.getX() + Math.min(40, r.getWidth() / 2), r.getY() + r.getHeight() / 2);
            pause(900);
        }
        return seen(selectedXpath);
    }

    /** "Passport / ID" is starred (accountant-marked) and holds no scan yet. Reads only. */
    public boolean passportMissing() {
        if (!bringUp("Tap to upload passport")) return false;
        boolean starred = labelOf("btnPassportUpload").trim().endsWith("*");
        boolean hasFile = el("passportFileContainer") != null;
        scrollToTop();
        return starred && !hasFile;
    }

    /**
     * Uploads the fixture image as the passport / ID scan when the field is starred and empty:
     * the image is pushed to the device's Pictures first (kept there), then "Tap to upload
     * passport / ID scan" → "Gallery" → the newest photo → send → its row shows. Returns null
     * when nothing was needed, "" when uploaded, else what stopped it.
     */
    public String uploadPassportIfRequired(String udid) {
        if (!passportMissing()) return null;
        Path img = Paths.get("src", "test", "resources", "fixtures", "zl_test_image.jpg");
        pushFixture(udid, img, "/sdcard/Pictures/e2e_android_passport.jpg");
        bringUp("Tap to upload passport");
        if (!tapId("btnPassportUpload")) return "no \"Tap to upload passport / ID scan\"";
        boolean sheet = false;
        long deadline = System.currentTimeMillis() + 8000;
        while (!sheet && System.currentTimeMillis() < deadline) {
            sheet = present(By.xpath("//*[" + rid("tvLabel") + " and @text='Gallery']"), Duration.ofMillis(400));
        }
        if (!sheet || !tapXpath("//*[" + rid("tvLabel") + " and @text='Gallery']")) return "the picker offered no \"Gallery\": " + describeScreen();
        for (int i = 0; i < 4; i++) {
            if (!tap(textMatches("(?i)(allow all.*|allow|while using the app)"), Duration.ofSeconds(1))) break;
        }
        MediaPreviewPage media = new MediaPreviewPage(driver);
        if (!media.isGalleryOpen()) return "the gallery didn't open: " + describeScreen();
        media.openAllMediaAlbumIfListed();
        if (media.selectPhotos(1) == 0) {
            back();
            return "the gallery shows no photo (the fixture was pushed to /sdcard/Pictures)";
        }
        if (!media.isSendFabVisible()) {
            back();
            return "no send button after picking the photo";
        }
        media.tapGallerySendFab();
        deadline = System.currentTimeMillis() + 90_000;
        while (System.currentTimeMillis() < deadline) {
            if (toolbarTitle().equalsIgnoreCase("COMPLETE YOUR DETAILS") && el("passportFileContainer") != null) {
                scrollToTop();
                return "";
            }
            pause(1000);
        }
        return "the passport scan didn't show on the form within 90 s: " + describeScreen();
    }

    /** {@code adb push} of a fixture to the device (kept there) + a media-store scan. */
    public static String pushFixture(String udid, Path local, String remote) {
        String adb = Paths.get(System.getProperty("user.home"), "Library", "Android", "sdk", "platform-tools", "adb").toString();
        List<String> base = new ArrayList<>(List.of(adb));
        if (udid != null && !udid.isBlank() && !"default".equals(udid)) base.addAll(List.of("-s", udid));
        StringBuilder out = new StringBuilder();
        List<List<String>> cmds = new ArrayList<>();
        List<String> push = new ArrayList<>(base);
        push.addAll(List.of("push", local.toAbsolutePath().toString(), remote));
        cmds.add(push);
        List<String> scan = new ArrayList<>(base);
        scan.addAll(List.of("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", "file://" + remote));
        cmds.add(scan);
        for (List<String> c : cmds) {
            try {
                Process pr = new ProcessBuilder(c).redirectErrorStream(true).start();
                if (!pr.waitFor(60, java.util.concurrent.TimeUnit.SECONDS)) pr.destroyForcibly();
                out.append(new String(pr.getInputStream().readAllBytes()).trim()).append(' ');
            } catch (java.io.IOException e) {
                out.append('[').append(e.getMessage()).append("] ");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return out.toString();
    }

    private boolean pickFirst(String id, String label) {
        if (!tapId(id)) return false;
        pause(1200);
        if (present(AppiumBy.id("android:id/button1"), Duration.ofSeconds(1))
                && present(AppiumBy.className("android.widget.DatePicker"), Duration.ofMillis(500))) {
            return tap(AppiumBy.id("android:id/button1"), Duration.ofSeconds(2)); // a date: today
        }
        if (el("recyclerOptions") != null) {
            if (label.toLowerCase().contains("country") && el("etSearch") != null) {
                typeIn("etSearch", "United Kingdom");
            }
            try {
                List<WebElement> opts = el("recyclerOptions").findElements(By.xpath("./*"));
                if (!opts.isEmpty()) {
                    opts.get(0).click();
                    pause(800);
                    return true;
                }
            } catch (WebDriverException ignored) {
            }
        }
        back();
        return false;
    }

    /** A test value for a field, from its label / hint (ios-e2e/deal-memo/dm.js → valueFor). */
    static String valueFor(String hint, String label) {
        String h = hint.toLowerCase();
        if (h.contains("iban")) return "GB82WEST12345698765432";
        if (h.matches("(?s).*(swift|bic).*")) return "WESTGB2L";
        if (h.contains("sort")) return "123456";
        if (h.contains("account number")) return "12345678";
        if (h.matches("(?s).*e-?mail.*")) return "e2e-android@example.com";
        if (h.matches("(?s).*(post ?code|postal).*")) return "SW1A 1AA";
        if (h.matches("(?s).*(insurance|\\bni\\b|national).*")) return "QQ123456C";
        if (h.contains("tax code")) return "1257L";
        if (h.contains("utr")) return "1234567890";
        if (h.matches("(?s).*(amount|pay|previous).*")) return "0";
        if (h.matches("(?s).*(phone|mobile|number|contact no).*")) return "7700900123";
        String v = "e2e " + label;
        return v.length() > 40 ? v.substring(0, 40) : v;
    }

    /** Last step "Save Details": "" when it saved and closed, else the dialog / screen it left. */
    public String saveDetails() {
        if (!"Save Details".equals(nextLabel())) return "not on the last step (" + stepTitle() + ")";
        tapId("btnNext");
        long deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            String d = dialogText(Duration.ZERO);
            if (d.contains(CYD_MISSING) || d.contains("Complete these before saving your details")) {
                tapDialogButton("Ok");
                return d;
            }
            if (!toolbarTitle().equalsIgnoreCase("COMPLETE YOUR DETAILS") && !toolbarTitle().isEmpty()) return "";
            pause(600);
        }
        return "still on Complete Your Details after 30 s (a server error is a Toast): " + describeScreen();
    }

    /** Leaves Complete Your Details with its Back button (step by step; step 1 closes it). */
    public boolean leaveCompleteYourDetails() {
        for (int i = 0; i < 5 && toolbarTitle().equalsIgnoreCase("COMPLETE YOUR DETAILS"); i++) cydBack();
        return !toolbarTitle().equalsIgnoreCase("COMPLETE YOUR DETAILS");
    }

    // ------------------------------------------------------------ signing (shared viewer + e-Signature picker)

    /** The shared viewer is open (its Sign Document button), with its toolbar title. */
    public boolean viewerOpen(Duration timeout) {
        return shown("signBtn", timeout) || shown("pdfViewer", Duration.ZERO);
    }

    /** Android keeps at most this many saved signatures per user (DocuSignManageSignaturesViewModel.maxPerType). */
    public static final int ESIGN_CAP = 3;

    /** The typed signature the kit makes for a signer (user, 22 Nov: always a new one, never a saved one). */
    public static String typedSignature(String signer) {
        String v = "e2e Android " + signer;
        return v.length() > 48 ? v.substring(0, 48) : v; // the field takes 48 characters
    }

    /**
     * Signs the document open in the viewer with a NEW typed signature (user, 22 Nov: never a saved
     * one — it may be the user's real signature): Sign Document → "Choose signature" → "Draw New"
     * → "Type your signature" → "e2e Android &lt;signer&gt;" → "Use this signature" (Android saves it to
     * the signer's e-Signature library: accepted) → the NEW card → "Ok" on the drag hint → Sign →
     * Submit → Yes. Returns "signed …" (the viewer closed) or what stopped it.
     */
    public String signInViewer(String signer) {
        if (!viewerOpen(Duration.ofSeconds(60))) return "no viewer opened: " + describeScreen();
        String title = toolbarTitle();
        boolean picker = false;
        for (int i = 0; i < 6 && !picker; i++) {
            tapId("signBtn");
            picker = shown("btnCreateNew", Duration.ofSeconds(8));
        }
        if (!picker) return "\"" + title + "\": Sign Document opened no \"Choose signature\" picker: " + describeScreen();
        pause(1200);
        List<String> before = cardLabels();
        if (before.size() >= ESIGN_CAP) {
            tapDialogButton("Cancel");
            return "the signer's e-Signature library already holds " + before.size() + " signatures — Android saves at most "
                    + ESIGN_CAP + ", so a new typed one can't be added (delete one under e-Signature → saved signatures)";
        }
        String typed = typedSignature(signer);
        tapId("btnCreateNew");
        if (!shown("cardType", Duration.ofSeconds(10))) return "Draw New opened no \"Type your signature\" card: " + describeScreen();
        tapId("cardType");
        if (!shown("etTyped", Duration.ofSeconds(6))) return "no \"Your name\" field: " + describeScreen();
        typeIn("etTyped", typed);
        hideKeyboard();
        tapId("btnUse");
        // The save re-fetches the library, which reopens the picker with the new card.
        long deadline = System.currentTimeMillis() + 60_000;
        List<String> after = List.of();
        while (System.currentTimeMillis() < deadline) {
            if (shown("btnCreateNew", Duration.ZERO)) {
                after = cardLabels();
                if (after.size() > before.size()) break;
            }
            pause(800);
        }
        if (after.size() <= before.size()) {
            return "the new signature \"" + typed + "\" didn't come back in \"Choose signature\" within 60 s (saved: "
                    + before.size() + " before, " + after.size() + " now): " + describeScreen();
        }
        int idx = newCardIndex(before, after);
        String how = "a new typed signature \"" + typed + "\" (saved to the e-Signature library; card " + (idx + 1) + " of " + after.size()
                + (idx < 0 ? ", order unclear — took the first" : "") + ")";
        if (!tapCard(Math.max(idx, 0))) return "couldn't pick the new signature's card: " + describeScreen();
        // Drag hint ("Drag and drop the highlighted signature …") → Ok; the default spot is kept.
        if (hasTextContaining("Drag and drop the highlighted signature", Duration.ofSeconds(30))) {
            if (!tapId("rightButton")) tapText("Ok");
        }
        if (!shown("signDocumentMatCardVw", Duration.ofSeconds(15))) return "no \"Sign\" after placing " + how + ": " + describeScreen();
        tapId("signDocumentMatCardVw");
        deadline = System.currentTimeMillis() + 45_000;
        boolean submit = false;
        while (System.currentTimeMillis() < deadline && !submit) {
            WebElement s = el("submitBtn");
            try {
                submit = s != null && s.isEnabled();
            } catch (WebDriverException ignored) {
            }
            if (!submit) pause(600);
        }
        if (!submit) return "no \"Submit\" after Sign: " + describeScreen();
        tapId("submitBtn");
        if (!hasTextContaining("Are you sure you placed the signature", Duration.ofSeconds(8))) {
            return "no \"Are you sure you placed the signature in the correct position?\": " + describeScreen();
        }
        if (!tapId("rightButton")) tapText("Yes");
        deadline = System.currentTimeMillis() + 120_000;
        while (System.currentTimeMillis() < deadline) {
            if (el("signBtn") == null && el("submitBtn") == null && el("pdfViewer") == null) return "signed (" + how + ")";
            pause(1000);
        }
        return "the viewer \"" + title + "\" didn't close 2 min after Yes: " + describeScreen();
    }

    /**
     * Which card of the picker is the one just saved: the card list is compared with the one
     * before (each card shows its date, "MMM dd, yyyy"). -1 when every card reads the same.
     */
    static int newCardIndex(List<String> before, List<String> after) {
        if (before.isEmpty()) return 0;
        int n = after.size();
        boolean first = after.subList(1, n).equals(before);
        boolean last = after.subList(0, n - 1).equals(before);
        if (first && !last) return 0;
        if (last && !first) return n - 1;
        if (!first && !last) {
            for (int i = 0; i < n; i++) {
                String l = after.get(i);
                if (java.util.Collections.frequency(after, l) > java.util.Collections.frequency(before, l)) return i;
            }
        }
        return -1;
    }

    /** All saved-signature cards, including those scrolled off the picker's row (read with invisible nodes on). */
    private List<WebElement> savedCards() {
        try {
            driver.setSetting("allowInvisibleElements", true);
        } catch (WebDriverException ignored) {
        }
        try {
            WebElement row = null;
            for (WebElement e : driver.findElements(byId("rowSaved"))) {
                row = e;
                break;
            }
            return row == null ? List.of() : row.findElements(By.xpath("./*"));
        } catch (WebDriverException e) {
            return List.of();
        } finally {
            try {
                driver.setSetting("allowInvisibleElements", false);
            } catch (WebDriverException ignored) {
            }
        }
    }

    /** The cards' captions (their date), left to right. */
    private List<String> cardLabels() {
        List<String> out = new ArrayList<>();
        for (WebElement c : savedCards()) {
            String label = "";
            try {
                for (WebElement t : c.findElements(By.className("android.widget.TextView"))) {
                    String x = String.valueOf(t.getText()).trim();
                    if (!x.isEmpty()) label = x;
                }
            } catch (WebDriverException ignored) {
            }
            out.add(label);
        }
        return out;
    }

    /** Taps card {@code index}, scrolling the picker's row sideways until it is on screen. */
    private boolean tapCard(int index) {
        int w = driver.manage().window().getSize().getWidth();
        for (int i = 0; i < 5; i++) {
            List<WebElement> cards = savedCards();
            if (index >= cards.size()) return false;
            try {
                org.openqa.selenium.Rectangle r = cards.get(index).getRect();
                if (r.getX() >= 0 && r.getX() + r.getWidth() <= w * 0.97) {
                    tapAt(r.getX() + r.getWidth() / 2, r.getY() + r.getHeight() / 2);
                    pause(1500);
                    return true;
                }
                int y = r.getY() + r.getHeight() / 2;
                if (r.getX() + r.getWidth() > w * 0.97) swipe((int) (w * 0.75), y, (int) (w * 0.25), y);
                else swipe((int) (w * 0.25), y, (int) (w * 0.75), y);
            } catch (WebDriverException e) {
                return false;
            }
        }
        return false;
    }

    /** Leaves the viewer unsigned (Back → "Yes" on the snackbar prompt). */
    public void leaveViewerUnsigned() {
        back();
        if (present(text("Yes"), Duration.ofSeconds(3))) tapText("Yes");
        pause(1200);
    }

    // ------------------------------------------------------------ NDA

    /** My NDA: "No NDA yet", or the NDA's status chip and buttons. Backs out of an auto-opened letter. */
    public List<String> myNda() {
        List<String> out = new ArrayList<>();
        waitNoSpinner(Duration.ofSeconds(20));
        if (hasText("Your details", Duration.ofSeconds(3)) || hasText("Save details", Duration.ofSeconds(1))) {
            out.add("the letter screen opened by itself (left without saving)");
            back();
            if (hasText("Discard", Duration.ofSeconds(2))) tapText("Discard");
            pause(1200);
        }
        if (hasText("No NDA yet", Duration.ofSeconds(4))) {
            out.add("No NDA yet");
            if (hasText("Nothing has been sent to you. If production sends one it will appear here.", Duration.ofSeconds(1))) {
                out.add("Nothing has been sent to you. If production sends one it will appear here.");
            }
            return out;
        }
        String status = textOf("tvStatus");
        if (!status.isEmpty()) out.add("status=" + status);
        for (String b : new String[]{"btnViewPdf", "btnSign", "btnFill"}) {
            String t = textOf(b);
            if (!t.isEmpty()) out.add(t);
        }
        String doc = textOf("tvDocument");
        if (!doc.isEmpty()) out.add("document=" + doc);
        return out;
    }

    // ------------------------------------------------------------ coordinator screens (read-only)

    public boolean fabShown() {
        return shown("fabCreate", Duration.ofSeconds(3));
    }

    /** FAB "Create Deal Memo" → the gate's sheet / dialog texts. Nothing is picked. */
    public List<String> openCreateGate() {
        List<String> out = new ArrayList<>();
        if (!tapId("fabCreate")) return out;
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            for (String t : new String[]{"Union", "Non-Union", "Set up Deal Memo first", "Open Deal Memo Setup"}) {
                if (!out.contains(t) && present(text(t), Duration.ZERO)) out.add(t);
            }
            if (out.contains("Non-Union") || out.contains("Set up Deal Memo first")) break;
            pause(500);
        }
        return out;
    }

    /** Closes the Create gate without choosing anything. */
    public void closeCreateGate() {
        if (present(text("Set up Deal Memo first"), Duration.ZERO)) tapDialogButton("Cancel");
        else back();
        pause(900);
    }

    /** The Notices section's group / control texts present now (scrolled). */
    public List<String> noticesTexts() {
        waitNoSpinner(Duration.ofSeconds(20));
        List<String> all = screenTextsScrolled(6);
        scrollToTop();
        return all;
    }

    /** All Deals banners ({@code tvNominalsBanner}, approvers banner). */
    public List<String> allDealsBanners() {
        List<String> out = new ArrayList<>();
        String n = textOf("tvNominalsBanner");
        if (!n.isEmpty()) out.add(n);
        String a = textOf("tvApproversBanner");
        if (!a.isEmpty()) out.add(a);
        return out;
    }

    /** Row actions of a crew's row: Chase label, Delete / History icons (looked at, never tapped). */
    public List<String> rowActions(String name) {
        List<String> out = new ArrayList<>();
        String base = "//*[" + rid("tvCrewName") + " and @text=" + xq(name) + "]/ancestor::*[.//*[" + rid("tvStatus") + "]][1]";
        String chase = cell(base, "btnChase");
        if (!chase.isEmpty()) out.add(chase);
        try {
            if (!driver.findElements(By.xpath(base + "//*[" + rid("btnDelete") + "]")).isEmpty()) out.add("Delete");
            if (!driver.findElements(By.xpath(base + "//*[" + rid("btnHistory") + "]")).isEmpty()) out.add("History");
            if (!driver.findElements(By.xpath(base + "//*[" + rid("tvPendingNominals") + "]")).isEmpty()) out.add("Pending Nominals");
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    /** The "Edit deal memo" sheet's options (titles), opened from the footer "Edit". */
    public List<String> editMenuOptions() {
        List<String> out = new ArrayList<>();
        if (!hasText("Edit deal memo", Duration.ofSeconds(6))) return out;
        for (String t : new String[]{"Update Non-Union Pay Breakdown", "Update Nominals", "Edit Deal Memo"}) {
            if (present(text(t), Duration.ofMillis(400))) out.add(t);
        }
        return out;
    }

    // ------------------------------------------------------------ helpers

    /**
     * Tools tab → search → is a row named one of {@code names} listed (the row labels only, not
     * the search box)? Leaves the Tools tab open. False when the Tools tab can't be read.
     */
    public static boolean toolRowListed(AndroidDriver driver, String... names) {
        ToolsPage tools = new ToolsPage(driver);
        if (!tools.openToolsTab() || !tools.isLoaded(Duration.ofSeconds(15))) return false;
        for (String n : names) {
            tools.searchTools(n);
            pause(800);
            if (tools.toolNames().stream().anyMatch(t -> t.trim().equalsIgnoreCase(n))) return true;
        }
        tools.clearSearch();
        return false;
    }

    /** XPath string literal for any text (quotes included). */
    static String xq(String s) {
        if (!s.contains("'")) return "'" + s + "'";
        if (!s.contains("\"")) return "\"" + s + "\"";
        StringBuilder b = new StringBuilder("concat(");
        String[] parts = s.split("'", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) b.append(",\"'\",");
            b.append("'").append(parts[i]).append("'");
        }
        return b.append(")").toString();
    }

    /** "#DM-123" → "DM-123" (the reference without its "#"). */
    public static String ref(String number) {
        Matcher m = Pattern.compile("((?:DM|DRFT)-[\\w-]+)").matcher(number == null ? "" : number);
        return m.find() ? m.group(1) : "";
    }

    /** A centred swipe up inside the lower part of the screen (keeps clear of the toolbar). */
    public void nudgeUp() {
        Dimension s = driver.manage().window().getSize();
        swipe(s.getWidth() / 2, (int) (s.getHeight() * 0.78), s.getWidth() / 2, (int) (s.getHeight() * 0.45));
    }
}
