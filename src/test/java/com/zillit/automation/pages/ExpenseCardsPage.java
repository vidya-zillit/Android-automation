package com.zillit.automation.pages;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.By;
import org.openqa.selenium.Rectangle;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;
import java.io.StringReader;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tools → PRODUCTION EXPENSE CARDS (Account Hub card expenses), crew side: the holder (Card, My
 * Transactions, Card Extension) and the approver (Approval Queue). Map: android-map-expense-cards.md
 * (origin/development, 21 Nov 2026).
 *
 * <p>Every Card screen is built in Kotlin from plain Views: NO resource ids or content-descs in the
 * bodies, only the shared toolbar ({@code headerText} / {@code backBtn}) and the Material bottom-sheet
 * frame ({@code design_bottom_sheet}). So rows are found by their texts and the clickable
 * {@code LinearLayout} holding them, and every list rebuilds on socket / badge events — re-find after
 * each action.
 *
 * <ul>
 *   <li><b>Landing</b> "Production Expense Cards": tiles "My Transactions" / "Card" / "Card Extension",
 *       "Approval Queue" (approver), "Pending Coding" (coordinator with coding on). The Tools tile always
 *       gives the crew view, even to an accountant.</li>
 *   <li><b>Card</b>: search "Search by holder, department...", pills "All (n)" …, gradient card rows
 *       ("•••• 1111" / "•••• ••••", UPPERCASE status pill, trash ImageView on own requested / pending /
 *       rejected cards, "Edit"), FAB "+" → "Request New Card"; a row → "Card Details".</li>
 *   <li><b>My Transactions</b>: count "N receipts", rows (vendor = the receipt's description, pill
 *       "Unreconciled" until a statement line matches, then the status title-cased, trash unless approved /
 *       posted), FAB "⬆" only with an active card → "Upload Receipts".</li>
 *   <li><b>Approval Queue</b>: tabs "Cards" / "Receipts / Transactions"; pending card rows (not
 *       tappable) with "Reject" · "Approve"; receipt rows → "Receipt Details" sheet.</li>
 *   <li><b>Card Extension</b>: "My top-up requests" rows → "Top-up details" → "View history".</li>
 * </ul>
 *
 * Sheets are {@code CardBottomSheet}s: bold title, scrolling content, a right-aligned button bar in a
 * HorizontalScrollView (buttons are TextViews). Back closes a sheet. Toasts aren't readable: every check
 * is on what stays on screen.
 */
public class ExpenseCardsPage extends TextScreenPage {

    /** Tools row labels (server label first; labels.json card_expenses_label = "Card Expenses"). */
    public static final String[] TOOL_NAMES = {"Production Expense Cards", "Card Expenses", "Expense Cards"};
    public static final String LANDING = "Production Expense Cards";

    // Landing tiles: title + subtitle.
    public static final String TRANSACTIONS = "My Transactions";
    public static final String TRANSACTIONS_SUB = "My card receipts";
    public static final String CARD = "Card";
    public static final String CARD_SUB = "Cards in my name";
    public static final String EXTENSION = "Card Extension";
    public static final String EXTENSION_SUB = "Request & track your card top-ups";
    public static final String QUEUE = "Approval Queue";
    public static final String QUEUE_SUB = "Receipts awaiting approval";
    public static final String CODING = "Pending Coding";
    public static final String CODING_SUB = "Receipts awaiting budget coding";

    // Card tab and its sheets.
    public static final String NO_CARDS = "No cards found";
    public static final String REQUEST_SHEET = "Request New Card";
    public static final String EDIT_SHEET = "Edit Card Details";
    public static final String DELETE_SHEET = "Delete Card?";
    public static final String SELECT_CURRENCY = "Select currency";
    public static final String CURRENCY_SHEET = "Select Currency";
    public static final String LIMIT_HINT = "Proposed monthly limit";
    public static final String REASON_HINT = "Why do you need this card?";
    public static final String REQUEST_INFO = "Your card request will be sent to the accounts team for review";
    public static final String CARD_DETAILS = "Card Details";

    // Approval Queue.
    public static final String TAB_CARDS = "Cards";
    public static final String TAB_RECEIPTS = "Receipts / Transactions";
    public static final String PENDING_BADGE = "PENDING APPROVAL";
    public static final String REJECT_CARD_SHEET = "Reject Card";
    public static final String REJECT_RECEIPT_SHEET = "Reject Receipt";
    public static final String REJECT_HINT = "Reason for rejection...";

    // My Transactions.
    public static final String UPLOAD_FAB = "⬆";
    public static final String UPLOAD_SHEET = "Upload Receipts";
    public static final String PICK_FILE = "Tap to select receipt image or PDF";
    public static final String DATE_HINT = "Date (YYYY-MM-DD)";
    public static final String AMOUNT_HINT = "Amount (";
    public static final String VENDOR_HINT = "Vendor";
    public static final String ADD_ANOTHER = "+ Add Another Receipt";
    public static final String LIMIT_ERROR = "exceeds the card";
    public static final String RECEIPT_DETAILS = "Receipt Details";
    public static final String EDIT_RECEIPT = "Edit Receipt";
    public static final String EDIT_RESUBMIT = "Edit & Resubmit Receipt";
    public static final String DELETE_RECEIPT = "Delete Receipt?";
    public static final String NO_RECEIPTS = "No receipts found";
    public static final String UNRECONCILED = "Unreconciled";

    // Coding Queue (coordinator).
    public static final String CODING_QUEUE = "Coding Queue";
    public static final String CODE_SHEET = "Code Receipt";
    public static final String COST_CODE_SHEET = "Select Cost Code";
    public static final String SUBMIT_CODING = "Submit for Approval";
    public static final String APPROVE_CODING = "Approve & Submit";

    // Card Extension.
    public static final String TOPUP_SHEET = "Request top up";
    public static final String TOPUP_AMOUNT_HINT = "0.00";
    public static final String TOPUP_REASON_HINT = "Why do you need this top up?";
    public static final String MY_TOPUPS = "My top-up requests";
    public static final String NO_TOPUPS = "No top-ups yet";
    public static final String TOPUP_DETAILS = "Top-up details";
    public static final String TOPUP_HISTORY = "Top-up history";

    /** The open bottom sheet (Material frame; the only id the sheets have). */
    private static final String SHEET = "//*[contains(@resource-id,'id/design_bottom_sheet')]";
    private static final String BULLETS = "••••";
    /** A card row on the Card tab: the clickable gradient card holding "•••• …". */
    private static final String CARD_ROW = "//android.widget.LinearLayout[@clickable='true'][.//android.widget.TextView[starts-with(@text,'"
            + BULLETS + " ')]]";
    /** A pending card row in the Approval Queue (not tappable): the box whose own badge reads PENDING APPROVAL. */
    private static final String PENDING_ROW = "//android.widget.LinearLayout[./android.widget.TextView[@text='" + PENDING_BADGE + "']]";

    private static final Pattern LAST4 = Pattern.compile("^" + BULLETS + " (\\d{4})$");
    private static final Pattern CARD_PILL = Pattern.compile(
            "^(DIGITAL ACTIVE|ACTIVE|SUSPENDED|REQUESTED|REJECTED|IN-PROGRESS|APPROVED|OVERRIDE|CANCELLED|CLOSED|PENDING \\(\\d+/\\d+\\))$");
    private static final Pattern RECEIPT_PILL = Pattern.compile(
            "^(Unreconciled|Pending Receipt|Pending Code|Pending Coding|Awaiting Approval|Pending Approval|Approved|Rejected|Posted|"
                    + "Queried|Under Review|Escalated|Pending|Matched|Coded|Submitted|Override|Processed|Confirmed Personal)$");
    private static final Pattern MONEY = Pattern.compile("^(\\D{1,4}?)\\s?([\\d,]+(?:\\.\\d{1,2})?)$");

    public ExpenseCardsPage(AndroidDriver driver) {
        super(driver);
    }

    // ================================================================ static readers

    /** "•••• 1234" on a card row → "1234" ("" for a request: "•••• ••••"). */
    public static String last4(List<String> row) {
        for (String t : row) {
            Matcher m = LAST4.matcher(t);
            if (m.find()) return m.group(1);
        }
        return "";
    }

    /** The card row's UPPERCASE status pill ("REQUESTED", "PENDING (0/1)", "DIGITAL ACTIVE" …), or "". */
    public static String cardPill(List<String> row) {
        for (String t : row) if (CARD_PILL.matcher(t).matches()) return t;
        return "";
    }

    /** Active or digital-active (a live card that can take receipts). */
    public static boolean isActive(List<String> row) {
        String p = cardPill(row);
        return p.equals("ACTIVE") || p.equals("DIGITAL ACTIVE");
    }

    /** A request row (proposed limit) showing exactly this whole limit, e.g. "€450". */
    public static boolean showsLimit(List<String> row, int limit) {
        String n = String.format(Locale.UK, "%,d", limit);
        for (String t : row) if (t.matches("^\\D{0,5}" + Pattern.quote(n) + "$")) return true;
        return false;
    }

    /** The receipt row's status pill ("Unreconciled", "Approved", "Rejected", "Posted" …), or "". */
    public static String receiptPill(List<String> row) {
        for (String t : row) if (RECEIPT_PILL.matcher(t).matches()) return t;
        return "";
    }

    /** "€481.75" → 481.75 (NaN when the text isn't an amount). */
    public static double money(String s) {
        if (s == null) return Double.NaN;
        Matcher m = MONEY.matcher(s.trim());
        if (!m.find()) return Double.NaN;
        try {
            return Double.parseDouble(m.group(2).replace(",", ""));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** "€481.75" → "€" ("" when the text isn't an amount). */
    public static String symbol(String s) {
        if (s == null) return "";
        Matcher m = MONEY.matcher(s.trim());
        return m.find() ? m.group(1).trim() : "";
    }

    /** XPath string literal for any text (apostrophes included). */
    static String xq(String s) {
        if (!s.contains("'")) return "'" + s + "'";
        if (!s.contains("\"")) return "\"" + s + "\"";
        StringBuilder b = new StringBuilder("concat(");
        String[] parts = s.split("'", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) b.append(", \"'\", ");
            b.append('\'').append(parts[i]).append('\'');
        }
        return b.append(')').toString();
    }

    // ================================================================ generic helpers

    private List<WebElement> all(By by) {
        try {
            return driver.findElements(by);
        } catch (WebDriverException e) {
            return List.of();
        }
    }

    private WebElement first(By by) {
        List<WebElement> l = all(by);
        return l.isEmpty() ? null : l.get(0);
    }

    // ---------------- page-source snapshots (one round trip per look at a screen of rows)

    private static final XPathFactory XPF = XPathFactory.newInstance();
    private static final Pattern BOUNDS = Pattern.compile("\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]");

    /** The current window's hierarchy (UiAutomator2 page source, visible nodes only), or null. */
    private Document snapshot() {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(false);
            f.setExpandEntityReferences(false);
            return f.newDocumentBuilder().parse(new InputSource(new StringReader(driver.getPageSource())));
        } catch (Exception e) {
            return null;
        }
    }

    /** Nodes of a snapshot matching an XPath (the same XPath the driver would take), in document order. */
    private static List<Element> select(Document d, String xpath) {
        List<Element> out = new ArrayList<>();
        if (d == null) return out;
        try {
            NodeList nl = (NodeList) XPF.newXPath().evaluate(xpath, d, XPathConstants.NODESET);
            for (int i = 0; i < nl.getLength(); i++) if (nl.item(i) instanceof Element e) out.add(e);
        } catch (XPathExpressionException ignored) {
        }
        return out;
    }

    private static List<Element> select(Element scope, String relXpath) {
        List<Element> out = new ArrayList<>();
        try {
            NodeList nl = (NodeList) XPF.newXPath().evaluate(relXpath, scope, XPathConstants.NODESET);
            for (int i = 0; i < nl.getLength(); i++) if (nl.item(i) instanceof Element e) out.add(e);
        } catch (XPathExpressionException ignored) {
        }
        return out;
    }

    /** The TextView texts inside a node, top to bottom. */
    private static List<String> textsOf(Element e) {
        List<String> out = new ArrayList<>();
        NodeList nl = e.getElementsByTagName("android.widget.TextView");
        for (int i = 0; i < nl.getLength(); i++) {
            String t = ((Element) nl.item(i)).getAttribute("text");
            if (t != null && !t.isBlank()) out.add(t.trim());
        }
        return out;
    }

    /** Taps the centre of a snapshot node's bounds (true when it had bounds). */
    private boolean tapNode(Element e) {
        Matcher m = BOUNDS.matcher(e.getAttribute("bounds"));
        if (!m.find()) return false;
        int x = (Integer.parseInt(m.group(1)) + Integer.parseInt(m.group(3))) / 2;
        int y = (Integer.parseInt(m.group(2)) + Integer.parseInt(m.group(4))) / 2;
        tapAt(x, y);
        pause(600);
        return true;
    }

    /**
     * A fingerprint of the screen's texts, to tell when scrolling stopped moving it (texts only: a
     * pull-to-refresh spinner or a list rebuild with the same rows doesn't count as movement).
     */
    private int signature() {
        Document d = snapshot();
        return d == null ? 0 : String.join("|", textsOf(d.getDocumentElement())).hashCode();
    }

    /**
     * Scrolls the screen until {@code by} shows: first down, then back up. Stops a direction when the
     * screen no longer changes.
     */
    public boolean seek(By by, int maxSwipes) {
        if (present(by, Duration.ofMillis(600))) return true;
        for (int dir = 0; dir < 2; dir++) {
            int before = signature();
            for (int i = 0; i < maxSwipes; i++) {
                if (dir == 0) swipeUp(); else swipeDown();
                if (present(by, Duration.ofMillis(500))) return true;
                int now = signature();
                if (now == before) break;
                before = now;
            }
        }
        return false;
    }

    /** Swipes down until the screen stops moving (the top of a list). */
    public void toTop() {
        int before = signature();
        for (int i = 0; i < 6; i++) {
            swipeDown();
            int now = signature();
            if (now == before) return;
            before = now;
        }
    }

    /** A short upward swipe (reveals the bottom of a row that is cut off). */
    public void nudgeUp() {
        org.openqa.selenium.Dimension s = driver.manage().window().getSize();
        swipe(s.getWidth() / 2, (int) (s.getHeight() * 0.62), s.getWidth() / 2, (int) (s.getHeight() * 0.45));
    }

    /** Pull to refresh (Card list, Approval Queue). */
    public void pullToRefresh() {
        toTop();
        org.openqa.selenium.Dimension s = driver.manage().window().getSize();
        swipe(s.getWidth() / 2, (int) (s.getHeight() * 0.30), s.getWidth() / 2, (int) (s.getHeight() * 0.75));
        pause(2500);
    }

    /** Sets the screen's search field (the first EditText). "" clears it. */
    public boolean setSearch(String text) {
        List<WebElement> fs = fields();
        if (fs.isEmpty()) return false;
        try {
            WebElement f = fs.get(0);
            f.click();
            f.clear();
            if (!text.isEmpty()) f.sendKeys(text);
            hideKeyboard();
            pause(1200);
            return true;
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** Retypes the EditText now showing {@code current} (e.g. an amount already typed). */
    public boolean retype(String current, String value) {
        WebElement f = first(By.xpath("//android.widget.EditText[@text=" + xq(current) + "]"));
        if (f == null) return false;
        try {
            f.click();
            f.clear();
            if (!value.isEmpty()) f.sendKeys(value);
            hideKeyboard();
            pause(500);
            return true;
        } catch (WebDriverException e) {
            return false;
        }
    }

    // ================================================================ landing

    /** Toolbar "Production Expense Cards" and the tile list loaded (metadata back). */
    public boolean waitLanding(Duration timeout) {
        if (!waitToolbarTitle(LANDING, timeout)) return false;
        return hasText(CARD_SUB, timeout);
    }

    /** The tile titles on the landing, in the app's order (title + subtitle both shown). */
    public List<String> tiles() {
        Map<String, String> known = new LinkedHashMap<>();
        known.put(TRANSACTIONS, TRANSACTIONS_SUB);
        known.put(CARD, CARD_SUB);
        known.put(EXTENSION, EXTENSION_SUB);
        known.put(QUEUE, QUEUE_SUB);
        known.put(CODING, CODING_SUB);
        Document d = snapshot();
        List<String> texts = d == null ? screenTexts() : textsOf(d.getDocumentElement());
        List<String> out = new ArrayList<>();
        known.forEach((t, sub) -> {
            if (texts.contains(t) && texts.contains(sub)) out.add(t);
        });
        return out;
    }

    /** The approver's "Approval Queue" tile (it can appear late: metadata, then a socket re-read). */
    public boolean hasQueueTile(Duration timeout) {
        return hasText(QUEUE_SUB, timeout);
    }

    /** Landing → a tile → its screen (toolbar title, case-insensitive: the toolbar is textAllCaps). */
    public boolean openTile(String title, String screenTitle) {
        if (!hasText(title, Duration.ofSeconds(8)) && !scrollToText(title)) return false;
        tapText(title);
        return waitToolbarTitle(screenTitle, Duration.ofSeconds(20));
    }

    // ================================================================ sheets

    /** Texts of the open bottom sheet, top to bottom (one snapshot). */
    public List<String> sheetTexts() {
        List<String> out = new ArrayList<>();
        for (Element sheet : select(snapshot(), SHEET)) out.addAll(textsOf(sheet));
        return out;
    }

    private By inSheet(String exact) {
        return By.xpath(SHEET + "//*[@text=" + xq(exact) + "]");
    }

    private By inSheetContaining(String part) {
        return By.xpath(SHEET + "//*[contains(@text," + xq(part) + ")]");
    }

    public boolean sheetShows(String exact, Duration timeout) {
        return present(inSheet(exact), timeout);
    }

    public boolean sheetShows(String exact) {
        return sheetShows(exact, Duration.ofSeconds(3));
    }

    public boolean sheetShowsContaining(String part, Duration timeout) {
        return present(inSheetContaining(part), timeout);
    }

    public boolean sheetShowsMatching(String regex) {
        for (String t : sheetTexts()) if (t.matches(regex)) return true;
        return false;
    }

    /** A sheet with this title is open. */
    public boolean sheetOpen(String title, Duration timeout) {
        return sheetShows(title, timeout);
    }

    /** Waits until no sheet shows this title (closed). */
    public boolean waitSheetGone(String title, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (!present(inSheet(title), Duration.ZERO)) return true;
            pause(500);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** The text right after {@code label} in the open sheet (read-only field value), or "". */
    public String sheetValueAfter(String label) {
        List<String> t = sheetTexts();
        int i = t.indexOf(label);
        return i >= 0 && i + 1 < t.size() ? t.get(i + 1) : "";
    }

    private void swipeSheet(boolean revealBelow) {
        WebElement s = first(By.xpath(SHEET));
        if (s == null) {
            if (revealBelow) swipeUp(); else swipeDown();
            return;
        }
        Rectangle r = s.getRect();
        int x = r.getX() + r.getWidth() / 2;
        int top = r.getY() + (int) (r.getHeight() * 0.30);
        int bottom = r.getY() + (int) (r.getHeight() * 0.72);
        if (revealBelow) swipe(x, bottom, x, top); else swipe(x, top, x, bottom);
    }

    /** Scrolls the sheet's content until {@code by} shows (down first, then up). */
    public boolean sheetSeek(By by, int maxSwipes) {
        if (present(by, Duration.ofMillis(500))) return true;
        for (int dir = 0; dir < 2; dir++) {
            String before = String.join("|", sheetTexts());
            for (int i = 0; i < maxSwipes; i++) {
                swipeSheet(dir == 0);
                if (present(by, Duration.ofMillis(400))) return true;
                String now = String.join("|", sheetTexts());
                if (now.equals(before)) break;
                before = now;
            }
        }
        return false;
    }

    /** Swipes the sheet's button bar (a HorizontalScrollView) to its other end. */
    private void swipeButtonBar() {
        WebElement bar = first(By.xpath(SHEET + "//android.widget.HorizontalScrollView"));
        if (bar == null) return;
        Rectangle r = bar.getRect();
        int y = r.getY() + r.getHeight() / 2;
        swipe(r.getX() + (int) (r.getWidth() * 0.85), y, r.getX() + (int) (r.getWidth() * 0.15), y);
    }

    /** Taps a sheet text / button: as shown, else after swiping the button bar, else after scrolling the content. */
    public boolean tapInSheet(String exact) {
        By by = inSheet(exact);
        if (!present(by, Duration.ofSeconds(2))) {
            swipeButtonBar();
            if (!present(by, Duration.ofMillis(600)) && !sheetSeek(by, 8)) return false;
        }
        return tap(by, Duration.ofSeconds(3));
    }

    /** Whether the sheet offers this button (button bar swiped / content scrolled to find it). */
    public boolean sheetHasButton(String exact) {
        By by = inSheet(exact);
        if (present(by, Duration.ofSeconds(1))) return true;
        swipeButtonBar();
        return present(by, Duration.ofMillis(800));
    }

    /** The {@code index}-th EditText of the open sheet. */
    private WebElement sheetField(int index) {
        List<WebElement> fs = all(By.xpath(SHEET + "//android.widget.EditText"));
        return index < fs.size() ? fs.get(index) : null;
    }

    public String sheetFieldText(int index) {
        WebElement f = sheetField(index);
        try {
            return f == null ? "" : String.valueOf(f.getText()).trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    public boolean setSheetField(int index, String value) {
        WebElement f = sheetField(index);
        if (f == null) return false;
        try {
            f.click();
            f.clear();
            if (!value.isEmpty()) f.sendKeys(value);
            hideKeyboard();
            pause(500);
            return true;
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** Types into the sheet field whose hint shows (scrolling the sheet to it first). */
    public boolean typeHint(String hint, String value) {
        By by = By.xpath(SHEET + "//android.widget.EditText[contains(@text," + xq(hint) + ")]");
        if (!sheetSeek(by, 8)) return false;
        return typeInField(hint, value);
    }

    /** Closes the open sheet with Back and waits for its title to go. */
    public boolean closeSheet(String title) {
        hideKeyboard();
        back();
        if (waitSheetGone(title, Duration.ofSeconds(4))) return true;
        back(); // the first Back only closed the keyboard
        return waitSheetGone(title, Duration.ofSeconds(4));
    }

    // ================================================================ Card tab

    /** The Card list settled: pills ("All (n)") or "No cards found". */
    public boolean waitCards(Duration timeout) {
        waitNoSpinner(timeout);
        return present(textMatches("^All \\(\\d+\\)$"), timeout) || hasText(NO_CARDS, Duration.ofSeconds(1));
    }

    /** n in the "All (n)" pill (-1 when not shown). */
    public int allCount() {
        String s = firstTextMatching("^All \\(\\d+\\)$");
        if (s.isEmpty()) return -1;
        return Integer.parseInt(s.replaceAll("\\D", ""));
    }

    /** The card rows on screen now (one snapshot), each as its node. */
    private List<Element> cardRowNodes() {
        return select(snapshot(), CARD_ROW);
    }

    /** The card rows on screen now, each as its texts. */
    public List<List<String>> visibleCardRows() {
        List<List<String>> out = new ArrayList<>();
        for (Element r : cardRowNodes()) out.add(textsOf(r));
        return out;
    }

    /** Every card row, scrolling top → bottom (deduped by their texts). */
    public List<List<String>> allCardRows() {
        toTop();
        List<List<String>> out = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        int before = 0;
        for (int i = 0; i < 12; i++) {
            for (List<String> r : visibleCardRows()) {
                String k = String.join("|", r);
                if (!seen.contains(k)) {
                    seen.add(k);
                    out.add(r);
                }
            }
            int now = signature();
            if (now == before) break;
            before = now;
            swipeUp();
        }
        toTop();
        return out;
    }

    /** The matching card row on screen now, or null. */
    private Element visibleCardRow(Predicate<List<String>> which) {
        for (Element r : cardRowNodes()) if (which.test(textsOf(r))) return r;
        return null;
    }

    /** The first card row (scrolling from the top) whose texts satisfy {@code which}, left on screen; or null. */
    private Element cardRow(Predicate<List<String>> which) {
        Element r = visibleCardRow(which);
        if (r != null) return r;
        toTop();
        int before = 0;
        for (int i = 0; i < 12; i++) {
            r = visibleCardRow(which);
            if (r != null) return r;
            int now = signature();
            if (now == before) break;
            before = now;
            swipeUp();
        }
        return null;
    }

    /** Whether a matching card row is listed (scrolling). */
    public boolean hasCardRow(Predicate<List<String>> which) {
        return cardRow(which) != null;
    }

    /** The matching card row's texts, or null. */
    public List<String> cardRowTexts(Predicate<List<String>> which) {
        Element r = cardRow(which);
        return r == null ? null : textsOf(r);
    }

    /** Waits (pull-to-refresh in between) for a matching card row; its texts or null. */
    public List<String> waitCardRow(Predicate<List<String>> which, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            List<String> r = cardRowTexts(which);
            if (r != null) return r;
            pullToRefresh();
        } while (System.currentTimeMillis() < deadline);
        return null;
    }

    /** Waits until no card row matches (pull-to-refresh in between). */
    public boolean waitCardRowGone(Predicate<List<String>> which, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (cardRow(which) == null) return true;
            pullToRefresh();
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** Taps the first node inside the matching card row that {@code rel} selects, nudging the row up when it's cut off. */
    private boolean tapInCardRow(Predicate<List<String>> which, String rel) {
        Element row = cardRow(which);
        for (int k = 0; k < 4 && row != null; k++) {
            List<Element> hit = select(row, rel);
            if (!hit.isEmpty()) {
                boolean ok = tapNode(hit.get(hit.size() - 1));
                pause(500);
                return ok;
            }
            nudgeUp();
            row = visibleCardRow(which);
        }
        return false;
    }

    /** Taps a button TextView ("Edit") inside the matching card row. */
    public boolean tapCardRowButton(Predicate<List<String>> which, String button) {
        return tapInCardRow(which, ".//android.widget.TextView[@text=" + xq(button) + "]");
    }

    /** Taps the trash icon (text-less clickable ImageView) on the matching card row. */
    public boolean tapCardRowTrash(Predicate<List<String>> which) {
        return tapInCardRow(which, ".//android.widget.ImageView[@clickable='true']");
    }

    /** Opens the matching card row's "Card Details" (taps its number, away from Edit / trash). */
    public boolean openCardRow(Predicate<List<String>> which) {
        Element row = cardRow(which);
        if (row == null) return false;
        List<Element> num = select(row, ".//android.widget.TextView[starts-with(@text,'" + BULLETS + "')]");
        if (!tapNode(num.isEmpty() ? row : num.get(0))) return false;
        return waitCardDetails(Duration.ofSeconds(30));
    }

    /** Card FAB "+" → "Request New Card". */
    public boolean openRequestSheet() {
        if (!present(text("+"), Duration.ofSeconds(10))) return false;
        tapText("+");
        return sheetOpen(REQUEST_SHEET, Duration.ofSeconds(10));
    }

    /** The request / edit sheet's currency row ("Select currency" until one is set). */
    public String sheetCurrency() {
        return sheetValueAfter("Card Currency");
    }

    /** Waits for the request sheet's currency to be pre-filled (Production Setup default); "" when it stays blank. */
    public String waitCurrencyPrefill(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            String c = sheetCurrency();
            if (!c.isEmpty() && !c.equals(SELECT_CURRENCY)) return c;
            pause(500);
        } while (System.currentTimeMillis() < deadline);
        return "";
    }

    /** "Select currency" → "Select Currency" sheet → search the code → its row. */
    public boolean pickCurrency(String code) {
        if (!tapInSheet(SELECT_CURRENCY)) return false;
        if (!present(byId("etSearch"), Duration.ofSeconds(15))) return false;
        try {
            WebElement s = driver.findElement(byId("etSearch"));
            s.click();
            s.sendKeys(code);
            hideKeyboard();
            pause(900);
            List<WebElement> rows = driver.findElements(byId("tvLabel"));
            WebElement pick = null;
            for (WebElement r : rows) {
                if (String.valueOf(r.getText()).matches("(?s).*\\b" + Pattern.quote(code) + "\\b.*")) {
                    pick = r;
                    break;
                }
            }
            if (pick == null && !rows.isEmpty()) pick = rows.get(0);
            if (pick == null) return false;
            pick.click();
            pause(1000);
        } catch (WebDriverException e) {
            return false;
        }
        return !sheetCurrency().equals(SELECT_CURRENCY);
    }

    // ================================================================ Card Details

    /** "Card Details" loaded: the amounts block shows (CARD LIMIT for live cards, PROPOSED LIMIT otherwise). */
    public boolean waitCardDetails(Duration timeout) {
        if (!waitToolbarTitle(CARD_DETAILS, timeout)) return false;
        waitNoSpinner(timeout);
        return hasAnyText(timeout, "CARD LIMIT", "PROPOSED LIMIT");
    }

    /** The value right after a label on Card Details ("AVAILABLE" → "€481.75"), or "". */
    public String detailValue(String label) {
        List<String> t = screenTexts();
        int i = t.indexOf(label);
        return i >= 0 && i + 1 < t.size() ? t.get(i + 1) : "";
    }

    /** "📜 History" → "Card History · ····1234" (or "Card History"); returns the sheet title or "". */
    public String openCardHistory() {
        if (!seek(text("📜 History"), 6)) return "";
        tapText("📜 History");
        By title = By.xpath(SHEET + "//android.widget.TextView[starts-with(@text,'Card History')]");
        if (!present(title, Duration.ofSeconds(10))) return "";
        WebElement t = first(title);
        try {
            return t == null ? "" : String.valueOf(t.getText()).trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    // ================================================================ Approval Queue

    /** The queue loaded: both tab cards show and the spinner is gone. */
    public boolean waitQueue(Duration timeout) {
        waitNoSpinner(timeout);
        return hasText(TAB_CARDS, timeout) && hasText(TAB_RECEIPTS, Duration.ofSeconds(3));
    }

    public boolean openQueueTab(String tab) {
        if (!tapText(tab)) return false;
        pause(1500);
        waitNoSpinner(Duration.ofSeconds(20));
        return true;
    }

    private static boolean showsMonthly(List<String> t, int limit) {
        String lim = String.format(Locale.UK, "%.2f", (double) limit) + "/mo";
        return t.stream().anyMatch(s -> s.endsWith(lim) && s.matches("^\\D{0,5}" + Pattern.quote(lim) + "$"));
    }

    /**
     * The pending row showing this run's limit ("€350.00/mo") and the holder's name; when the queue spells
     * the name differently from Settings, the row with the (run-unique) limit alone.
     */
    private Element visiblePendingRow(String holder, int limit) {
        Element limitOnly = null;
        for (Element r : select(snapshot(), PENDING_ROW)) {
            List<String> t = textsOf(r);
            if (!showsMonthly(t, limit)) continue;
            if (t.stream().anyMatch(s -> s.equalsIgnoreCase(holder))) return r;
            if (limitOnly == null) limitOnly = r;
        }
        return limitOnly;
    }

    /** The pending card row of this holder and limit ("€350.00/mo"), scrolling; null when not listed. */
    private Element pendingCardRow(String holder, int limit) {
        Element r = visiblePendingRow(holder, limit);
        if (r != null) return r;
        toTop();
        int before = 0;
        for (int i = 0; i < 10; i++) {
            r = visiblePendingRow(holder, limit);
            if (r != null) return r;
            int now = signature();
            if (now == before) break;
            before = now;
            swipeUp();
        }
        return null;
    }

    /** Waits (pull-to-refresh in between) for the pending card row; its texts or null. */
    public List<String> waitPendingCardRow(String holder, int limit, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            Element r = pendingCardRow(holder, limit);
            if (r != null) {
                List<String> t = textsOf(r);
                if (!t.contains("Reject") && t.stream().noneMatch(x -> x.startsWith("Awaiting Level"))) {
                    nudgeUp(); // the action line is cut off
                    Element again = visiblePendingRow(holder, limit);
                    if (again != null) t = textsOf(again);
                }
                return t;
            }
            pullToRefresh();
        } while (System.currentTimeMillis() < deadline);
        return null;
    }

    public boolean waitPendingCardRowGone(String holder, int limit, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (pendingCardRow(holder, limit) == null) return true;
            pullToRefresh();
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** Taps "Reject" / "Approve" on the pending card row (nudging it into view when cut off). */
    public boolean tapPendingRowButton(String holder, int limit, String button) {
        Element row = pendingCardRow(holder, limit);
        for (int k = 0; k < 4 && row != null; k++) {
            List<Element> b = select(row, ".//android.widget.TextView[@text=" + xq(button) + "]");
            if (!b.isEmpty()) return tapNode(b.get(0));
            nudgeUp();
            row = visiblePendingRow(holder, limit);
        }
        return false;
    }

    /** Waits (pull-to-refresh in between) for a queue receipt whose merchant matches, then opens "Receipt Details". */
    public boolean openQueueReceipt(String merchantRegex, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        By by = textMatches(merchantRegex);
        do {
            if (seek(by, 6)) {
                tap(by, Duration.ofSeconds(3));
                return sheetOpen(RECEIPT_DETAILS, Duration.ofSeconds(10));
            }
            pullToRefresh();
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** Waits until no queue receipt matches (pull-to-refresh in between). */
    public boolean waitQueueReceiptGone(String merchantRegex, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (!seek(textMatches(merchantRegex), 4)) return true;
            pullToRefresh();
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    // ================================================================ My Transactions

    /** My Transactions settled: the count line "N receipts" or "No receipts found". */
    public boolean waitReceipts(Duration timeout) {
        waitNoSpinner(timeout);
        return present(textMatches("^\\d+ receipts?$"), timeout) || hasText(NO_RECEIPTS, Duration.ofSeconds(1));
    }

    /** N in "N receipts" (-1 when not shown). */
    public int receiptCount() {
        String s = firstTextMatching("^\\d+ receipts?$");
        return s.isEmpty() ? -1 : Integer.parseInt(s.replaceAll("\\D", ""));
    }

    public boolean uploadFabShown(Duration timeout) {
        return present(text(UPLOAD_FAB), timeout);
    }

    private static String receiptRowXpath(String vendor) {
        return "//android.widget.LinearLayout[@clickable='true'][.//android.widget.TextView[@text=" + xq(vendor) + "]]";
    }

    /** The vendor's row on screen now (the innermost clickable box holding the exact vendor text), or null. */
    private Element visibleReceiptRow(String vendor) {
        List<Element> rows = select(snapshot(), receiptRowXpath(vendor));
        return rows.isEmpty() ? null : rows.get(rows.size() - 1);
    }

    /** The receipt row of this vendor (exact description), scrolled into view; null when not listed. */
    private Element receiptRow(String vendor) {
        if (!seek(text(vendor), 10)) return null;
        return visibleReceiptRow(vendor);
    }

    /** The row's texts (nudged so its bottom line — pill, trash — is in view), or null. */
    public List<String> receiptRowTexts(String vendor) {
        Element r = receiptRow(vendor);
        if (r == null) return null;
        List<String> t = textsOf(r);
        if (receiptPill(t).isEmpty()) {
            nudgeUp();
            Element again = visibleReceiptRow(vendor);
            if (again != null) t = textsOf(again);
        }
        return t;
    }

    /** Waits for the vendor's row (the list reloads on receipt sockets only; reopening between tries is the caller's). */
    public List<String> waitReceiptRow(String vendor, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            List<String> t = receiptRowTexts(vendor);
            if (t != null) return t;
            pause(1500);
        } while (System.currentTimeMillis() < deadline);
        return null;
    }

    public boolean waitReceiptRowGone(String vendor, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (!seek(text(vendor), 4)) return true;
            pause(1500);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** The vendor's trash icon on screen (nudging the row's bottom line into view), or null when it has none. */
    private Element receiptTrash(String vendor) {
        Element r = receiptRow(vendor);
        for (int k = 0; k < 3 && r != null; k++) {
            List<Element> icons = select(r, ".//android.widget.ImageView[@clickable='true']");
            if (!icons.isEmpty()) return icons.get(icons.size() - 1);
            if (!receiptPill(textsOf(r)).isEmpty()) return null; // bottom line in view, no trash
            nudgeUp();
            r = visibleReceiptRow(vendor);
        }
        return null;
    }

    /** Whether the vendor's row offers the trash icon (not on approved / posted receipts). */
    public boolean receiptHasTrash(String vendor) {
        return receiptTrash(vendor) != null;
    }

    /** Row trash → "Delete Receipt?" (framework AlertDialog). */
    public boolean tapReceiptTrash(String vendor) {
        Element t = receiptTrash(vendor);
        if (t == null || !tapNode(t)) return false;
        return hasText(DELETE_RECEIPT, Duration.ofSeconds(8));
    }

    /** The receipt row whose merchant text matches the regex (e.g. a statement line "NORTHGATE PHARMACY E2E ANDROID 7"), scrolled into view. */
    private Element receiptRowMatching(String regex) {
        if (!seek(textMatches(regex), 10)) return null;
        Element best = null;
        for (Element r : select(snapshot(), "//android.widget.LinearLayout[@clickable='true']")) {
            if (textsOf(r).stream().anyMatch(t -> t.matches(regex))) best = r; // document order: the innermost comes last
        }
        return best;
    }

    /** The texts of the receipt row matching the regex (bottom line nudged into view), or null. */
    public List<String> receiptRowTextsMatching(String regex) {
        Element r = receiptRowMatching(regex);
        if (r == null) return null;
        List<String> t = textsOf(r);
        if (receiptPill(t).isEmpty()) {
            nudgeUp();
            Element again = receiptRowMatching(regex);
            if (again != null) t = textsOf(again);
        }
        return t;
    }

    /** Taps a row button ("Upload Receipt") on the receipt row matching the regex. */
    public boolean tapReceiptRowButtonMatching(String regex, String button) {
        Element r = receiptRowMatching(regex);
        for (int k = 0; k < 3 && r != null; k++) {
            List<Element> b = select(r, ".//android.widget.TextView[@text=" + xq(button) + "]");
            if (!b.isEmpty()) return tapNode(b.get(0));
            nudgeUp();
            r = receiptRowMatching(regex);
        }
        return false;
    }

    /** Opens the receipt row matching the regex ("Receipt Details"). */
    public boolean openReceiptMatching(String regex) {
        if (!seek(textMatches(regex), 10)) return false;
        tap(textMatches(regex), Duration.ofSeconds(3));
        return sheetOpen(RECEIPT_DETAILS, Duration.ofSeconds(10)) || sheetOpen(EDIT_RESUBMIT, Duration.ofSeconds(2));
    }

    /** The framework dialog's message ({@code android:id/message}), or "". */
    public String dialogMessage() {
        WebElement m = first(AppiumBy.id("android:id/message"));
        try {
            return m == null ? "" : String.valueOf(m.getText()).trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    /** Taps the vendor's row: "Receipt Details", or "Edit & Resubmit Receipt" for a rejected receipt. */
    public boolean openReceipt(String vendor) {
        if (receiptRow(vendor) == null) return false;
        tap(text(vendor), Duration.ofSeconds(3));
        return sheetOpen(RECEIPT_DETAILS, Duration.ofSeconds(10)) || sheetOpen(EDIT_RESUBMIT, Duration.ofSeconds(2));
    }

    /** "⬆" → "Upload Receipts". */
    public boolean openUploadSheet() {
        if (!tapText(UPLOAD_FAB)) return false;
        return sheetOpen(UPLOAD_SHEET, Duration.ofSeconds(15));
    }

    /**
     * With several active cards the sheet asks which ("Card" → "Digital •••• 1234" → "Select card"): picks
     * the one ending {@code last4}. True when it is (or there is only one card, so no row).
     */
    public boolean chooseUploadCard(String last4) {
        By value = By.xpath(SHEET + "//android.widget.TextView[contains(@text,'" + BULLETS + " ') or @text='Select card']");
        WebElement v = first(value);
        if (v == null) return true;
        try {
            if (String.valueOf(v.getText()).trim().endsWith(BULLETS + " " + last4)) return true;
            v.click();
        } catch (WebDriverException e) {
            return false;
        }
        pause(1000);
        if (!tap(textContains(BULLETS + " " + last4), Duration.ofSeconds(8))) {
            back();
            return false;
        }
        pause(1500);
        WebElement now = first(value);
        try {
            return now != null && String.valueOf(now.getText()).trim().endsWith(BULLETS + " " + last4);
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** "Currency: EUR" in the upload sheet → "EUR" (the active card's currency), or "". */
    public String uploadCurrency() {
        for (String t : sheetTexts()) if (t.matches("^Currency: [A-Z]{3}$")) return t.substring(10);
        return "";
    }

    /**
     * The media picker (already asked for) → "Image Gallery" → the album named {@code bucket} → its photo → send.
     * True once the gallery has been left with the photo picked.
     */
    public boolean pickFromGallery(String bucket, Runnable prompts) {
        if (!present(text("Image Gallery"), Duration.ofSeconds(10))) return false;
        tapText("Image Gallery");
        pause(1500);
        prompts.run();
        By buckets = byId("recyclerViewBuckets");
        if (!present(buckets, Duration.ofSeconds(20))) {
            prompts.run();
            if (!present(buckets, Duration.ofSeconds(10))) return false;
        }
        By album = By.xpath("//*[contains(@resource-id,'appCompatTextViewBucketName') and @text=" + xq(bucket) + "]");
        if (!present(album, Duration.ofSeconds(3))) {
            try {
                driver.findElement(AppiumBy.androidUIAutomator(
                        "new UiScrollable(new UiSelector().scrollable(true)).setMaxSearchSwipes(15)"
                                + ".scrollIntoView(new UiSelector().text(\"" + q(bucket) + "\"))"));
            } catch (WebDriverException ignored) {
            }
            if (!present(album, Duration.ofSeconds(2)) && !seek(album, 10)) return false;
        }
        tap(album, Duration.ofSeconds(3));
        By photo = byId("imageViewPhotoMedia");
        if (!present(photo, Duration.ofSeconds(15))) return false;
        tap(photo, Duration.ofSeconds(3));
        pause(600);
        return tap(byId("floatingButtonSendMedia"), Duration.ofSeconds(8));
    }

    /**
     * The upload block's file area → {@link #pickFromGallery}. True when the block then shows the picked file
     * ("✅ … Change") and no block still asks for a file.
     */
    public boolean attachFromGallery(String bucket, Runnable prompts) {
        By pick = text(PICK_FILE);
        if (!sheetSeek(pick, 10)) return false;
        int changesBefore = all(inSheet("Change")).size();
        tap(pick, Duration.ofSeconds(3));
        if (!pickFromGallery(bucket, prompts)) return false;
        // Back on the sheet, the block re-renders with "✅ <file> · Change"; then no block may still ask for a file.
        long deadline = System.currentTimeMillis() + 40_000;
        while (System.currentTimeMillis() < deadline) {
            if (sheetOpen(UPLOAD_SHEET, Duration.ZERO)
                    && (all(inSheet("Change")).size() > changesBefore || (sheetShows("\u2705", Duration.ZERO) && !present(pick, Duration.ZERO)))) {
                break;
            }
            pause(800);
        }
        pause(800);
        return sheetOpen(UPLOAD_SHEET, Duration.ofSeconds(2)) && !sheetSeek(pick, 8);
    }

    /** "Edit Receipt" without a file: "📁  Upload Receipt" → {@link #pickFromGallery}; true when it shows "📎 <file> · Change". */
    public boolean attachInEditSheet(String bucket, Runnable prompts) {
        By upload = By.xpath(SHEET + "//android.widget.TextView[contains(@text,'Upload Receipt')]");
        if (!sheetSeek(upload, 8)) return false;
        tap(upload, Duration.ofSeconds(3));
        if (!pickFromGallery(bucket, prompts)) return false;
        long deadline = System.currentTimeMillis() + 40_000;
        while (System.currentTimeMillis() < deadline) {
            if (sheetOpen(EDIT_RECEIPT, Duration.ZERO) && sheetShows("\uD83D\uDCCE", Duration.ZERO)) return true;
            pause(800);
        }
        return sheetSeek(inSheet("\uD83D\uDCCE"), 6);
    }

    /** The open sheet's EditText right after a label ("MERCHANT / DESCRIPTION", "AMOUNT"): its text, or null when none. */
    public String sheetFieldAfter(String label) {
        By f = By.xpath(SHEET + "//*[@text=" + xq(label) + "]/following::android.widget.EditText[1]");
        if (!sheetSeek(f, 6)) return null;
        WebElement e = first(f);
        try {
            return e == null ? null : String.valueOf(e.getText()).trim();
        } catch (WebDriverException x) {
            return null;
        }
    }

    /** Types into the open sheet's EditText right after a label. */
    public boolean typeAfterLabel(String label, String value) {
        By f = By.xpath(SHEET + "//*[@text=" + xq(label) + "]/following::android.widget.EditText[1]");
        if (!sheetSeek(f, 6)) return false;
        try {
            WebElement e = first(f);
            if (e == null) return false;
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

    /** The file names the blocks show after a pick (text right after "✅"). */
    public List<String> pickedFileNames() {
        List<String> t = sheetTexts();
        List<String> out = new ArrayList<>();
        for (int i = 0; i + 1 < t.size(); i++) if (t.get(i).equals("✅")) out.add(t.get(i + 1));
        return out;
    }

    /** Taps the (still empty) date field: the framework DatePickerDialog opens on today. */
    public boolean openDatePicker() {
        By hint = By.xpath(SHEET + "//android.widget.EditText[@text=" + xq(DATE_HINT) + "]");
        if (!sheetSeek(hint, 8)) return false;
        tap(hint, Duration.ofSeconds(3));
        return present(AppiumBy.id("android:id/button1"), Duration.ofSeconds(8));
    }

    /**
     * With the DatePickerDialog open: whether {@code day} can be picked (its calendar cell's enabled flag),
     * or null when the cell isn't on screen (other month, or the spinner style).
     */
    public Boolean dayEnabled(LocalDate day) {
        String a = day.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH));
        String b = day.format(DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH));
        String c = day.format(DateTimeFormatter.ofPattern("dd MMMM yyyy", Locale.ENGLISH));
        for (WebElement e : all(descMatches("(?i).*(" + Pattern.quote(a) + "|" + Pattern.quote(b) + "|" + Pattern.quote(c) + ").*"))) {
            try {
                return Boolean.parseBoolean(e.getAttribute("enabled"));
            } catch (WebDriverException ignored) {
            }
        }
        return null;
    }

    /** The calendar cell of {@code day} on screen (content-desc "dd MMMM yyyy" and the like), or null. */
    private WebElement dayCell(LocalDate day) {
        String a = day.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH));
        String b = day.format(DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH));
        String c = day.format(DateTimeFormatter.ofPattern("dd MMMM yyyy", Locale.ENGLISH));
        String rx = "(?i)(.*\\D)?(" + Pattern.quote(a) + "|" + Pattern.quote(b) + "|" + Pattern.quote(c) + ")(\\D.*)?";
        return first(descMatches(rx));
    }

    /**
     * With the DatePickerDialog open (it starts on today): goes back month by month ({@code android:id/prev})
     * to {@code day} and taps its cell. True when the cell was tapped (then {@link #confirmDatePicker}).
     */
    public boolean pickDate(LocalDate day) {
        for (int i = 0; i < 14; i++) {
            WebElement cell = dayCell(day);
            if (cell != null) {
                try {
                    cell.click();
                    pause(500);
                    return true;
                } catch (WebDriverException ignored) {
                }
            }
            if (!tap(AppiumBy.id("android:id/prev"), Duration.ofSeconds(2))) return false;
            pause(500);
        }
        return false;
    }

    /** The upload sheet shows this picked date ("dd-MM-yyyy", as the date field prints it). */
    public boolean sheetShowsDate(LocalDate day) {
        By by = By.xpath(SHEET + "//android.widget.EditText[@text=" + xq(day.format(DateTimeFormatter.ofPattern("dd-MM-yyyy"))) + "]");
        return sheetSeek(by, 6);
    }

    /** OK on the DatePickerDialog (keeps today); true when the dialog closed. */
    public boolean confirmDatePicker() {
        if (!tap(AppiumBy.id("android:id/button1"), Duration.ofSeconds(4))) return false;
        long deadline = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < deadline) {
            if (!present(AppiumBy.id("android:id/datePicker"), Duration.ZERO)) return true;
            pause(300);
        }
        return false;
    }

    private static String submitLabel(int n) {
        return n == 1 ? "Submit 1 Receipt" : "Submit " + n + " Receipts";
    }

    /** Whether "Submit N Receipt(s)" is enabled (null when not found). */
    public Boolean submitEnabled(int n) {
        By by = inSheet(submitLabel(n));
        if (!sheetSeek(by, 10)) return null;
        WebElement e = first(by);
        try {
            return e == null ? null : Boolean.parseBoolean(e.getAttribute("enabled"));
        } catch (WebDriverException x) {
            return null;
        }
    }

    public boolean tapSubmit(int n) {
        By by = inSheet(submitLabel(n));
        if (!sheetSeek(by, 10)) return false;
        return tap(by, Duration.ofSeconds(3));
    }

    public boolean limitErrorShown(Duration timeout) {
        return sheetSeek(inSheetContaining(LIMIT_ERROR), 6) || sheetShowsContaining(LIMIT_ERROR, timeout);
    }

    public String limitErrorText() {
        WebElement e = first(inSheetContaining(LIMIT_ERROR));
        try {
            return e == null ? "" : String.valueOf(e.getText()).trim();
        } catch (WebDriverException x) {
            return "";
        }
    }

    public boolean addAnotherReceipt() {
        By by = inSheet(ADD_ANOTHER);
        if (!sheetSeek(by, 10)) return false;
        return tap(by, Duration.ofSeconds(3));
    }

    /** Edit Receipt: clears AMOUNT and taps "Save Changes" (refused: "Amount is required"). */
    public boolean clearAmountAndSave(String saveLabel) {
        By amount = By.xpath(SHEET + "//*[@text='AMOUNT']/following::android.widget.EditText[1]");
        if (!sheetSeek(amount, 6)) return false;
        try {
            WebElement f = first(amount);
            if (f == null) return false;
            f.click();
            f.clear();
            hideKeyboard();
        } catch (WebDriverException e) {
            return false;
        }
        pause(500);
        By save = inSheet(saveLabel);
        if (!sheetSeek(save, 8)) return false;
        return tap(save, Duration.ofSeconds(3));
    }

    /** Taps an in-content sheet button ("Save & Resubmit", "Save Changes"), scrolling to it. */
    public boolean tapSheetContentButton(String label) {
        By by = inSheet(label);
        if (!sheetSeek(by, 10)) return false;
        return tap(by, Duration.ofSeconds(3));
    }

    // ================================================================ Card Extension

    /** Card Extension loaded ("My top-up requests" header, rows or the empty state). */
    public boolean waitExtension(Duration timeout) {
        waitNoSpinner(timeout);
        return hasText(MY_TOPUPS, timeout) || hasText(NO_TOPUPS, Duration.ofSeconds(2));
    }

    /** Top-up rows on screen (each has an "AMOUNT" label). */
    public int topUpRowCount() {
        return all(text("AMOUNT")).size();
    }

    /** The first top-up row → "Top-up details". */
    public boolean openFirstTopUp() {
        if (!tap(text("AMOUNT"), Duration.ofSeconds(4))) return false;
        return sheetOpen(TOPUP_DETAILS, Duration.ofSeconds(8));
    }

    private static final Pattern TOPUP_STATUS = Pattern.compile("^(Pending|Completed|Partial|Skipped|Rejected)$");
    private static final String TOPUP_ROW = "//android.widget.LinearLayout[@clickable='true'][.//android.widget.TextView[@text='AMOUNT']]";

    /** A top-up row's status chip ("Pending", "Completed", "Partial", "Skipped", "Rejected"), or "". */
    public static String topUpStatus(List<String> row) {
        for (String t : row) if (TOPUP_STATUS.matcher(t).matches()) return t;
        return "";
    }

    /** The amount a top-up row shows ("€10.00" → 10.00; NaN when none). */
    public static double topUpAmount(List<String> row) {
        int i = row.indexOf("AMOUNT");
        return i >= 0 && i + 1 < row.size() ? money(row.get(i + 1)) : Double.NaN;
    }

    /** Every top-up row of the card ending {@code last4} ("····1234"), scrolling top → bottom. */
    public List<List<String>> topUpRows(String last4) {
        toTop();
        List<List<String>> out = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        int before = 0;
        for (int i = 0; i < 12; i++) {
            for (Element r : select(snapshot(), TOPUP_ROW)) {
                List<String> t = textsOf(r);
                String k = String.join("|", t);
                if (t.contains("\u00B7\u00B7\u00B7\u00B7" + last4) && !seen.contains(k)) {
                    seen.add(k);
                    out.add(t);
                }
            }
            int now = signature();
            if (now == before) break;
            before = now;
            swipeUp();
        }
        toTop();
        return out;
    }

    /** Opens the first top-up row (scrolling) whose texts satisfy {@code which} → "Top-up details". */
    public boolean openTopUp(Predicate<List<String>> which) {
        toTop();
        int before = 0;
        for (int i = 0; i < 12; i++) {
            for (Element r : select(snapshot(), TOPUP_ROW)) {
                if (which.test(textsOf(r))) {
                    List<Element> amount = select(r, ".//android.widget.TextView[@text='AMOUNT']");
                    if (!tapNode(amount.isEmpty() ? r : amount.get(0))) return false;
                    return sheetOpen(TOPUP_DETAILS, Duration.ofSeconds(8));
                }
            }
            int now = signature();
            if (now == before) break;
            before = now;
            swipeUp();
        }
        return false;
    }

    /** Card Extension's "＋  Request top up" (only with an active card). */
    public boolean topUpFabShown(Duration timeout) {
        return present(textContains("Request top up"), timeout);
    }

    /** "＋  Request top up" → the "Request top up" sheet. */
    public boolean openTopUpRequest() {
        if (!tap(textContains("Request top up"), Duration.ofSeconds(6))) return false;
        return sheetOpen(TOPUP_SHEET, Duration.ofSeconds(8));
    }

    /** In the "Request top up" sheet: amount and reason ("" leaves a field empty), then "Submit request". */
    public boolean submitTopUpRequest(String amount, String reason) {
        if (!amount.isEmpty() && !typeHint(TOPUP_AMOUNT_HINT, amount)) return false;
        if (!reason.isEmpty() && !typeHint(TOPUP_REASON_HINT, reason)) return false;
        return tapInSheet("Submit request");
    }

    // ================================================================ Coding Queue (coordinator)

    /** The Coding Queue loaded ("Coding Queue" header, rows or "No pending receipts in your departments."). */
    public boolean waitCodingQueue(Duration timeout) {
        waitNoSpinner(timeout);
        return present(textMatches("^\\d+ receipts? pending coding$"), timeout)
                || hasText("No pending receipts in your departments.", Duration.ofSeconds(2));
    }

    /** Waits for a receipt (by its vendor text) in the Coding Queue, reopening is the caller's; true when listed. */
    public boolean codingListed(String vendor, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (seek(text(vendor), 6)) return true;
            pause(1500);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** Taps the vendor's coding row → "Code Receipt". */
    public boolean openCoding(String vendor) {
        if (!seek(text(vendor), 8)) return false;
        tap(text(vendor), Duration.ofSeconds(3));
        return sheetOpen(CODE_SHEET, Duration.ofSeconds(10));
    }

    /**
     * "Code Receipt" → the cost-code button ("Search cost codes…") → "Select Cost Code": the code containing
     * {@code prefer} when listed, else the first code of the chart (never "Use …", which would add a new code).
     * Returns the picked label, or "" when nothing could be picked.
     */
    public String pickCostCode(String prefer) {
        By btn = By.xpath(SHEET + "//android.widget.TextView[@text=" + xq("Search cost codes\u2026") + "]");
        if (!sheetSeek(btn, 8)) return "";
        tap(btn, Duration.ofSeconds(3));
        if (!sheetOpen(COST_CODE_SHEET, Duration.ofSeconds(8))) return "";
        By search = By.xpath(SHEET + "//android.widget.EditText");
        if (present(search, Duration.ofSeconds(3)) && !prefer.isEmpty()) {
            typeInField("Search cost codes", prefer);
            pause(800);
        }
        for (int pass = 0; pass < 2; pass++) {
            List<String> t = sheetTexts();
            int none = t.indexOf("\u2014 None (clear)");
            for (int i = Math.max(none + 1, 0); i < t.size(); i++) {
                String label = t.get(i);
                if (label.equals("\u2713") || label.startsWith("Use \"") || label.equals(COST_CODE_SHEET)) continue;
                if (pass == 0 && !label.contains(prefer)) continue;
                if (tapInSheet(label)) {
                    pause(800);
                    return label;
                }
            }
            if (pass == 0 && present(search, Duration.ofSeconds(1))) {
                setSheetField(0, "");
                pause(800);
            }
        }
        return "";
    }

    // ================================================================ upload extras

    /** Ticks a CheckBox of the upload block ("Request top-up", "Mark as urgent"); true when it reads checked. */
    public boolean tickInSheet(String label) {
        By box = By.xpath(SHEET + "//android.widget.CheckBox[@text=" + xq(label) + "]");
        if (!sheetSeek(box, 8)) return false;
        WebElement b = first(box);
        try {
            if (b != null && !Boolean.parseBoolean(b.getAttribute("checked"))) b.click();
            pause(400);
            WebElement again = first(box);
            return again != null && Boolean.parseBoolean(again.getAttribute("checked"));
        } catch (WebDriverException e) {
            return false;
        }
    }
}
