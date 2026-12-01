package com.zillit.automation.pages;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import io.appium.java_client.android.nativekey.AndroidKey;
import io.appium.java_client.android.nativekey.KeyEvent;
import org.openqa.selenium.By;
import org.openqa.selenium.Rectangle;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * Tools → ASSET REGISTER (assetregister/ui, XML views with ids; origin/development, 21 Nov). The Tools row
 * ({@code asset_report_tool}) opens {@code AssetRegisterActivity}: search "Search assets, vendors, refs…", an
 * icon-only Filters button ({@code assetFilterBtn}, badge = active filters), Export (content-desc "Export"), the
 * cards ({@code assetName}, {@code assetRefs} "12-001 · PO-0029", {@code assetQxu} "1 × £150.00", {@code assetEtag}
 * PURCHASE / RENTAL / CONSUMPTION, {@code assetDept} "{vendor} · {department}") and the TOTAL bar.
 *
 * <p>Keep / Sell is not shown on a card: read it on the detail ({@code catKeep} / {@code catSell}: the chosen card
 * carries {@code catoptCheck}) or through Filters → CATEGORY. A category tap SAVES AT ONCE (and tapping the chosen
 * card clears it) — never tap one in a read-only check. The filter state lives in a process-wide store
 * ({@code AssetStore}) and survives closing the screen, so {@link #resetAll()} starts every case clean. Add file →
 * "Document" opens the system file picker (DocumentsUI, outside the app); Export and opening a file leave the app
 * (ACTION_VIEW). Toasts ("Asset updated", "Note saved", "You don't have export access") aren't readable on Android 12+.
 */
public class AssetRegisterPage extends IdScreenPage {

    public static final String[] TOOL_NAMES = {"Asset Register", "Asset Report", "Assets Report"};
    /** The register's columns in the web permission grid (zillit_web/e2e/asset-register/ar.js TOOL). */
    public static final List<String> WEB_TOOL = List.of("Asset Register", "Asset Report");

    public static final String TITLE = "ASSET REGISTER";
    public static final String SEARCH_HINT = "Search assets, vendors, refs…";
    public static final String EMPTY_TITLE = "No matching assets";
    public static final String EMPTY_SUB = "Try a different filter or search term.";
    public static final String NOTE_HINT = "Add a note about this asset…";
    public static final String UNSAVED_TITLE = "Unsaved note";
    public static final String UNSAVED_MSG = "You have unsaved changes to the note. Save before leaving?";
    public static final String PENDING = "Pending upload";

    public AssetRegisterPage(AndroidDriver driver) {
        super(driver);
    }

    // ------------------------------------------------------------------ list

    public boolean isList(Duration timeout) {
        if (!waitToolbarTitle(TITLE, timeout)) return false;
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        pause(600);
        while (System.currentTimeMillis() < deadline) {
            if (el("assetProgress") == null && (el("assetName") != null || el("assetEmptyTitle") != null
                    || hasText("Couldn't load assets", Duration.ZERO))) return true;
            pause(500);
        }
        return false;
    }

    public String searchHint() {
        WebElement e = el("assetSearch");
        try {
            String h = e == null ? "" : e.getAttribute("hint");
            return h == null || "null".equals(h) ? "" : h.trim();
        } catch (WebDriverException x) {
            return "";
        }
    }

    public void search(String q) {
        typeIn("assetSearch", q);
        pause(700);
    }

    public boolean emptyShown() {
        return EMPTY_TITLE.equals(textOf("assetEmptyTitle"));
    }

    public String totalCount() {
        return textOf("assetTotalCount");
    }

    public String totalSum() {
        return textOf("assetTotalSum");
    }

    public boolean filterBadgeShown() {
        return el("assetFilterBadge") != null && !textOf("assetFilterBadge").isEmpty();
    }

    /** One card as the list shows it. */
    public record Card(String name, String refs, String total, String qxu, String etag, String edate, String dept) {
        String sig() {
            return name + "|" + refs + "|" + total + "|" + qxu + "|" + dept;
        }

        /** The department part of "{vendor} · {department}". */
        public String department() {
            int i = dept.lastIndexOf(" · ");
            return i < 0 ? dept : dept.substring(i + 3).trim();
        }

        public String vendor() {
            int i = dept.lastIndexOf(" · ");
            return i < 0 ? "" : dept.substring(0, i).trim();
        }
    }

    private static String sub(WebElement card, By by) {
        try {
            List<WebElement> els = card.findElements(by);
            return els.isEmpty() ? "" : String.valueOf(els.get(0).getText()).trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    /** The cards on screen now, read from one page-source snapshot (see {@link #snapshot()}). */
    public List<Card> visibleCards() {
        List<Card> out = new ArrayList<>();
        for (Element n : cardNodes(snapshot())) out.add(cardOf(n));
        return out;
    }

    // ------------------------------------------------------------------ page-source reads
    //
    // 24 Nov, SM-A156E (new build): element lookups under a RecyclerView row (rv.findElements("./*") and then the row's
    // ids) gave the first card's texts for every row. visibleCards read 1 of the 4 cards on screen (AAR-01, AAR-02),
    // and the matched card's click opened nothing (AAR-04, AAR-05, AAR-06). Rows are now read from one page-source
    // snapshot and tapped at their own bounds, as ExpenseCardsPage does.

    private static List<Element> cardNodes(Document d) {
        return rowNodes(d, "assetRecycler", "assetName");
    }

    private static Card cardOf(Element n) {
        return new Card(textIn(n, "assetName"), textIn(n, "assetRefs"), textIn(n, "assetTotal"), textIn(n, "assetQxu"),
                textIn(n, "assetEtag"), textIn(n, "assetEdate"), textIn(n, "assetDept"));
    }


    private Rectangle rect(String id) {
        WebElement e = el(id);
        try {
            return e == null ? null : e.getRect();
        } catch (WebDriverException x) {
            return null;
        }
    }

    private void swipeList(boolean towardsEnd) {
        Rectangle r = rect("assetRecycler");
        if (r == null) {
            if (towardsEnd) swipeUp(); else swipeDown();
            return;
        }
        int x = r.getX() + r.getWidth() / 2;
        int top = r.getY() + (int) (r.getHeight() * 0.3), bottom = r.getY() + (int) (r.getHeight() * 0.7);
        if (towardsEnd) swipe(x, bottom, x, top); else swipe(x, top, x, bottom);
    }

    /** Every card, scrolled top to bottom (as filtered now). */
    public List<Card> allCards() {
        for (int i = 0; i < 10; i++) swipeList(false);
        LinkedHashMap<String, Card> seen = new LinkedHashMap<>();
        int still = 0;
        for (int i = 0; i < 50 && still < 2; i++) {
            int before = seen.size();
            for (Card c : visibleCards()) seen.putIfAbsent(c.sig(), c);
            still = seen.size() == before ? still + 1 : 0;
            swipeList(true);
        }
        for (int i = 0; i < 10; i++) swipeList(false);
        return new ArrayList<>(seen.values());
    }

    /**
     * Opens the card with this name (and refs, when given), searched by its name first. Taps the card's name, then (if no
     * detail opened) the middle of the card.
     */
    public boolean openAsset(String name, String refs) {
        search(name.toLowerCase(java.util.Locale.ROOT));
        for (int i = 0; i < 6; i++) {
            for (Element n : cardNodes(snapshot())) {
                Card c = cardOf(n);
                if (!name.equalsIgnoreCase(c.name()) || !(refs == null || refs.isEmpty() || refs.equals(c.refs()))) continue;
                List<Element> title = nodes(n, ".//*[" + ridIs("assetName") + "]");
                if (tapNode(title.isEmpty() ? n : title.get(0)) && waitDetail(Duration.ofSeconds(10))) return true;
                return tapNode(n) && waitDetail(Duration.ofSeconds(15));
            }
            swipeList(true);
        }
        return false;
    }

    // ------------------------------------------------------------------ filters

    public boolean openFilters() {
        if (!tapId("assetFilterBtn")) return false;
        return shown("assetCatChips", Duration.ofSeconds(6));
    }

    public boolean filtersOpen() {
        return el("assetCatChips") != null;
    }

    /** The sheet's texts (title, group labels, chips, departments, footer), scrolled through. */
    /** The last {@link #filterTexts()} read, top to bottom; the chip readers fall back to it. */
    private List<String> lastSheet = new ArrayList<>();

    public List<String> filterTexts() {
        List<String> all = new ArrayList<>(screenTexts());
        try {
            driver.findElement(AppiumBy.androidUIAutomator(
                    "new UiScrollable(new UiSelector().resourceIdMatches(\".*:id/assetFiltersScroll\")).scrollToEnd(6)"));
        } catch (WebDriverException ignored) {
        }
        for (String t : screenTexts()) if (!all.contains(t)) all.add(t);
        lastSheet = new ArrayList<>(all);
        return all;
    }

    public boolean departmentGroupShown() {
        return el("assetDeptLabel") != null || el("assetDeptOpts") != null;
    }

    public List<String> categoryChips() {
        List<String> c = chipTexts("assetCatChips");
        return c.isEmpty() ? between("CATEGORY", "CURRENCY") : c;
    }

    public List<String> currencyChips() {
        List<String> c = chipTexts("assetCurChips");
        return c.isEmpty() ? between("CURRENCY", "DEPARTMENT") : c;
    }

    /**
     * The sheet's texts between two group headings, in order. Used when the chip group can't be found by its id (24 Nov:
     * the chips read [] while the sheet listed "CATEGORY, All, Keep, Sell, CURRENCY, …").
     */
    private List<String> between(String from, String to) {
        try {
            driver.findElement(AppiumBy.androidUIAutomator(
                    "new UiScrollable(new UiSelector().resourceIdMatches(\".*:id/assetFiltersScroll\")).scrollToBeginning(6)"));
        } catch (WebDriverException ignored) {
            // the sheet isn't scrollable: its top is in view
        }
        List<String> got = slice(screenTexts(), from, to);
        // 24 Nov r9: the chip group and the scrolled-to-top screen both read [] while filterTexts() had listed
        // "CATEGORY, All, Keep, Sell, CURRENCY, …" a moment before. That full read is the sheet in order, so use it.
        return got.isEmpty() ? slice(lastSheet, from, to) : got;
    }

    private static List<String> slice(List<String> t, String from, String to) {
        int a = -1;
        for (int i = 0; i < t.size(); i++) if (t.get(i).equalsIgnoreCase(from)) { a = i; break; }
        if (a < 0) return new ArrayList<>();
        int b = -1;
        for (int i = a + 1; i < t.size(); i++) if (t.get(i).equalsIgnoreCase(to)) { b = i; break; }
        if (b < 0) b = Math.min(t.size(), a + 6);
        return new ArrayList<>(t.subList(a + 1, b));
    }

    /**
     * The chip labels of a chip group, in order. Chips are read by their text, whatever their class: Material Chips are
     * CheckBoxes, not TextViews (24 Nov: the TextView read gave [] with All / Keep / Sell on screen).
     */
    private List<String> chipTexts(String groupId) {
        List<String> out = new ArrayList<>();
        for (Element g : nodes(snapshot(), "//*[" + ridIs(groupId) + "]")) {
            for (Element c : nodes(g, ".//*[@text != '']")) {
                String t = c.getAttribute("text").trim();
                if (!t.isEmpty() && !out.contains(t)) out.add(t);
            }
            break;
        }
        return out;
    }

    /** Taps a CATEGORY chip ("All" / "Keep" / "Sell"); the list re-renders behind the sheet at once. */
    public boolean tapCategoryChip(String label) {
        try {
            WebElement g = el("assetCatChips");
            if (g == null) return false;
            for (WebElement c : g.findElements(By.xpath(".//*[@text != '']"))) {
                if (label.equals(String.valueOf(c.getText()).trim())) {
                    c.click();
                    pause(900);
                    return true;
                }
            }
        } catch (WebDriverException ignored) {
        }
        return false;
    }

    public String applyText() {
        return textOf("assetApply");
    }

    /** "Show N assets" only closes the sheet. */
    public void applyFilters() {
        if (!tapId("assetApply")) back();
        pause(800);
    }

    public boolean resetShown() {
        return el("assetFiltersReset") != null;
    }

    /** Filters → Reset (when shown) → close; and an empty search (the filter store outlives the screen). */
    public void resetAll() {
        if (openFilters()) {
            if (resetShown()) {
                tapId("assetFiltersReset");
                pause(800);
            }
            applyFilters();
        }
        String s = textOf("assetSearch");
        if (!s.isEmpty() && !SEARCH_HINT.equals(s)) search("");
    }

    /** Whether Filters → CATEGORY {category} lists the card (the filter is then reset). */
    public boolean listedUnder(String category, String name) {
        if (!openFilters()) return false;
        tapCategoryChip(category);
        applyFilters();
        search(name.toLowerCase(java.util.Locale.ROOT));
        boolean in = visibleCards().stream().anyMatch(c -> c.name().equalsIgnoreCase(name));
        search("");
        if (openFilters()) {
            tapCategoryChip("All");
            if (resetShown()) tapId("assetFiltersReset");
            applyFilters();
        }
        return in;
    }

    // ------------------------------------------------------------------ detail

    public boolean waitDetail(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (el("detailTitle") != null && el("catKeep") != null) {
                pause(1500);
                return true;
            }
            pause(400);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    public boolean detailOpen() {
        return el("detailTitle") != null;
    }

    public String detailTitle() {
        return textOf("detailTitle");
    }

    private boolean checked(String cardId) {
        WebElement card = el(cardId);
        try {
            return card != null && card.findElements(byId("catoptCheck")).stream().anyMatch(WebElement::isDisplayed);
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** "Keep", "Sell" or "" — which category card carries the check. */
    public String category() {
        scrollToId("catSell");
        if (checked("catKeep")) return "Keep";
        if (checked("catSell")) return "Sell";
        return "";
    }

    /** Taps the Keep / Sell card: an instant server write (the chosen card clears it). */
    public void tapCategory(String category) {
        scrollToId("Keep".equals(category) ? "catKeep" : "catSell");
        tapId("Keep".equals(category) ? "catKeep" : "catSell");
        pause(2000);
    }

    /** Taps until the detail reads {@code want} ("" = none); at most two taps. */
    public boolean setCategory(String want) {
        for (int i = 0; i < 3; i++) {
            String now = category();
            if (now.equals(want)) return true;
            tapCategory(want.isEmpty() ? now : want);
        }
        return category().equals(want);
    }

    public String cardSub(String cardId) {
        WebElement card = el(cardId);
        return card == null ? "" : sub(card, byId("catoptSub"));
    }

    public Map<String, String> details() {
        Map<String, String> m = new LinkedHashMap<>();
        for (String id : new String[]{"valVendor", "valDept", "valExpense", "valQty", "valUnit", "valTotal"}) m.put(id, textOf(id));
        return m;
    }

    /**
     * Whether the note can be typed in. The detail screen keeps it disabled while the asset loads and turns it on only once
     * it is ready, and only for a user who can edit (AssetDetailActivity: Hydrate.Loading → setEditingEnabled(false),
     * Ready → setEditingEnabled(canEdit)). So this waits up to 10 s for it to turn on (24 Nov r9: AAR-04 read it while
     * loading and said user2, an admin, couldn't edit; the screenshot a moment later showed it editable).
     */
    public boolean noteEnabled() {
        long end = System.currentTimeMillis() + 10_000;
        do {
            scrollToId("detailNote");
            WebElement n = el("detailNote");
            try {
                if (n != null && n.isEnabled()) return true;
            } catch (WebDriverException ignored) {
            }
            pause(700);
        } while (System.currentTimeMillis() < end);
        return false;
    }

    public String noteText() {
        scrollToId("detailNote");
        String t = textOf("detailNote");
        return NOTE_HINT.equals(t) ? "" : t;
    }

    public void typeNote(String text) {
        typeIn("detailNote", text);
    }

    public boolean noteSaveEnabled() {
        WebElement b = el("detailSave");
        try {
            return b != null && b.isEnabled();
        } catch (WebDriverException e) {
            return false;
        }
    }

    public void saveNote() {
        scrollToId("detailSave");
        tapId("detailSave");
        pause(2500);
    }

    public String meta() {
        scrollToId("detailMeta");
        return textOf("detailMeta");
    }

    public String savedIndicator() {
        return textOf("detailSavedTxt");
    }

    public boolean headerSaveShown() {
        return el("detailHeaderSave") != null;
    }

    public void headerSave() {
        tapId("detailHeaderSave");
        pause(4000);
    }

    public boolean addTileShown() {
        return bringAddTile();
    }

    /**
     * Brings the attachments row's "Add file" tile into view. The row scrolls sideways, and once earlier runs' files pile up
     * the tile can sit off screen (24 Nov, AAR-04 / AAR-07: "no Add file" while AAR-06 edited the same asset). Swipes the
     * row towards its end, then back towards its start, looking for it.
     */
    private boolean bringAddTile() {
        scrollToId("detailAtt");
        if (addTile() != null) return true;
        for (int dir = 0; dir < 2; dir++) {
            for (int i = 0; i < 5; i++) {
                Rectangle r = rect("detailAtt");
                if (r == null || r.getWidth() < 200) return addTile() != null;
                int y = r.getY() + r.getHeight() / 2;
                if (dir == 0) swipe(r.getX() + (int) (r.getWidth() * 0.85), y, r.getX() + (int) (r.getWidth() * 0.15), y);
                else swipe(r.getX() + (int) (r.getWidth() * 0.15), y, r.getX() + (int) (r.getWidth() * 0.85), y);
                pause(500);
                if (addTile() != null) return true;
            }
        }
        return addTile() != null;
    }

    /**
     * The "Add file" tile. AssetDetailActivity includes it as {@code <include android:id="@+id/detailAttAdd">}, and an
     * include's id replaces the included root's, so on the device it reads "detailAttAdd", not "attAddTile" (24 Nov:
     * never found under attAddTile). Both are tried.
     */
    private WebElement addTile() {
        WebElement e = el("attAddTile");
        if (e == null) e = el("detailAttAdd");
        if (e == null) {
            scrollToId("detailAttAdd");
            e = el("detailAttAdd");
        }
        if (e == null) e = addFileText();
        return e;
    }

    /**
     * The tile's "Add" label, when the tile can't be found by its id (24 Nov r9: AAR-04 / AAR-07 found no attAddTile /
     * detailAttAdd while the screenshot showed the "Add file" tile left of the attachments). The label isn't clickable,
     * so a tap on it lands on the tile. Only taken when "file" (the tile's second line) is on screen too.
     */
    private WebElement addFileText() {
        try {
            if (driver.findElements(AppiumBy.androidUIAutomator("new UiSelector().text(\"file\")")).isEmpty()) return null;
            for (WebElement t : driver.findElements(AppiumBy.androidUIAutomator("new UiSelector().text(\"Add\")"))) {
                if (t.isDisplayed()) return t;
            }
        } catch (WebDriverException ignored) {
        }
        return null;
    }

    public String attachmentCount() {
        scrollToId("detailAttCount");
        return textOf("detailAttCount");
    }

    /** "3 files" / "1 file" / "3 files · 1 pending" → 3 (0 when unreadable). */
    public static int files(String count) {
        Matcher m = Pattern.compile("^(\\d+) files?").matcher(count == null ? "" : count.trim());
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    public record Tile(String kind, String name, String size) {
    }

    public List<Tile> tiles() {
        scrollToId("detailAtt");
        List<Tile> out = new ArrayList<>();
        for (int pass = 0; pass < 4; pass++) {
            for (Element t : rowNodes(snapshot(), "detailAtt", "attName")) {
                String name = textIn(t, "attName");
                if (name.isEmpty() || out.stream().anyMatch(x -> x.name().equals(name))) continue;
                out.add(new Tile(textIn(t, "attKind"), name, textIn(t, "attSize")));
            }
            Rectangle r = rect("detailAtt");
            if (r == null || r.getWidth() < 200) break;
            swipe(r.getX() + (int) (r.getWidth() * 0.85), r.getY() + r.getHeight() / 2,
                    r.getX() + (int) (r.getWidth() * 0.15), r.getY() + r.getHeight() / 2);
        }
        return out;
    }

    /** Stages the removal of the tile named {@code name} (its {@code attRemove}, content-desc "Export"); Save persists it. */
    public boolean removeTile(String name) {
        scrollToId("detailAtt");
        for (int pass = 0; pass < 4; pass++) {
            for (Element t : rowNodes(snapshot(), "detailAtt", "attName")) {
                if (!name.equals(textIn(t, "attName"))) continue;
                List<Element> rm = nodes(t, ".//*[" + ridIs("attRemove") + "]");
                if (rm.isEmpty() || !tapNode(rm.get(0))) return false;
                pause(900);
                return true;
            }
            Rectangle r = rect("detailAtt");
            if (r == null) return false;
            swipe(r.getX() + (int) (r.getWidth() * 0.85), r.getY() + r.getHeight() / 2,
                    r.getX() + (int) (r.getWidth() * 0.15), r.getY() + r.getHeight() / 2);
        }
        return false;
    }

    /** Add file → "Document" → the system picker → {@code fileName}. True once back in the app. */
    public boolean addDocument(String fileName, String appPkg) {
        if (!bringAddTile()) return false;
        try {
            addTile().click();
        } catch (WebDriverException e) {
            return false;
        }
        pause(1200);
        if (!tapText("Document")) return false;
        return pickInDocumentsUi(fileName, appPkg);
    }

    private String pkgNow() {
        try {
            return driver.getCurrentPackage();
        } catch (WebDriverException e) {
            return "";
        }
    }

    /** Picks a file in DocumentsUI (as shown, else through its search). */
    public boolean pickInDocumentsUi(String fileName, String appPkg) {
        long deadline = System.currentTimeMillis() + 15_000;
        while (!pkgNow().contains("documentsui") && System.currentTimeMillis() < deadline) pause(500);
        if (!pkgNow().contains("documentsui")) return false;
        pause(1500);
        boolean picked = tap(text(fileName), Duration.ofSeconds(3));
        if (!picked) {
            boolean search = tap(desc("Search"), Duration.ofSeconds(3))
                    || tap(AppiumBy.androidUIAutomator("new UiSelector().resourceIdMatches(\".*:id/option_menu_search\")"), Duration.ofSeconds(2));
            if (search) {
                try {
                    WebElement box = driver.findElement(By.className("android.widget.EditText"));
                    box.sendKeys(fileName.replaceAll("\\.pdf$", ""));
                    driver.pressKey(new KeyEvent(AndroidKey.ENTER));
                } catch (WebDriverException ignored) {
                }
                picked = tap(text(fileName), Duration.ofSeconds(12));
            }
        }
        if (!picked) {
            // Roots drawer → the device's storage → Documents.
            if (tap(desc("Show roots"), Duration.ofSeconds(2))) {
                tap(textMatches("(?i)(documents|internal storage|.*storage.*|sdk_gphone.*|pixel.*)"), Duration.ofSeconds(3));
                tap(text("Documents"), Duration.ofSeconds(3));
                picked = tap(text(fileName), Duration.ofSeconds(6));
            }
        }
        long back = System.currentTimeMillis() + 15_000;
        while (picked && !appPkg.equals(pkgNow()) && System.currentTimeMillis() < back) pause(500);
        return picked && appPkg.equals(pkgNow());
    }

    // ------------------------------------------------------------------ export

    /** Export → the "Export" dialog (PDF / Excel (XLSX)) — false when it doesn't open (no export access toast). */
    public boolean openExport() {
        tapId("assetExportBtn");
        return present(AppiumBy.androidUIAutomator("new UiSelector().resourceId(\"android:id/text1\").text(\"PDF\")"), Duration.ofSeconds(4));
    }

    public List<String> exportItems() {
        List<String> out = new ArrayList<>();
        try {
            for (WebElement e : driver.findElements(AppiumBy.id("android:id/text1"))) out.add(String.valueOf(e.getText()).trim());
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    public boolean pickExport(String item) {
        return tap(AppiumBy.androidUIAutomator("new UiSelector().resourceId(\"android:id/text1\").text(\"" + q(item) + "\")"),
                Duration.ofSeconds(3));
    }

    /** The dialog's title: android:id/alertTitle, or the app's own AppCompat {@code alertTitle} (A001T, 23 Nov). */
    public String dialogTitle() {
        try {
            List<WebElement> t = driver.findElements(AppiumBy.id("android:id/alertTitle"));
            if (t.isEmpty()) t = driver.findElements(AppiumBy.id(driver.getCurrentPackage() + ":id/alertTitle"));
            return t.isEmpty() ? "" : String.valueOf(t.get(0).getText()).trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    public String dialogMessage() {
        try {
            List<WebElement> t = driver.findElements(AppiumBy.id("android:id/message"));
            return t.isEmpty() ? "" : String.valueOf(t.get(0).getText()).trim();
        } catch (WebDriverException e) {
            return "";
        }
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
}
