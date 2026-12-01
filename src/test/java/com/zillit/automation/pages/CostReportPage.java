package com.zillit.automation.pages;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.By;
import org.openqa.selenium.ScreenOrientation;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Tools → COST REPORT (Account Hub). READ-ONLY on Android for every role (no role
 * check in the app; the tool's Viewing hides or shows the Tools row). XML screens
 * with stable resource ids (code survey of origin/development, 21 Nov 2026):
 *
 * <ul>
 *   <li>CostReportActivity "Cost Report": {@code tabLayout} tabs "Current CR" /
 *       "Posted CRs" (tap only — pager swipe is off; both tabs load at once, so ids
 *       like {@code progressBar} / {@code tvError} exist twice: use the DISPLAYED one).</li>
 *   <li>Current CR: filters {@code spCompany} ("All companies" first) /
 *       {@code spBudget} / {@code spCurrency}; "WEEK TO DATE UP TO" +
 *       {@code btnWtdDay} (system date picker); {@code btnFullscreen}
 *       ("⛶ Fullscreen"); the table is a rotated WebView ({@code liveWebView}, no
 *       WEBVIEW context) — or {@code tvError}.</li>
 *   <li>Posted CRs: {@code swipeRefresh} + {@code recyclerView} rows
 *       ({@code tvCadence} DAILY / WEEKLY / PERIOD LOCK / AD-HOC, {@code tvTitle},
 *       {@code tvPeriod}, {@code tvPosted}, {@code tvLedger} "Posted to ledger",
 *       {@code tvBy}); empty "No posted cost reports yet".</li>
 *   <li>Detail "Posted Cost Report": {@code tvTitle}, {@code tvPostNote}, meta rows
 *       {@code metaCadence/metaPeriod/metaPosted/metaBy} ({@code tvLabel}/{@code tvValue}),
 *       {@code btnViewReport} → landscape viewer ({@code fsWebView}, {@code btnClose}),
 *       {@code tvFooterMeta} "Snapshot id: …".</li>
 * </ul>
 */
public class CostReportPage extends TextScreenPage {

    public static final String[] TOOL_NAMES = {"Cost Report"};
    public static final List<String> CADENCES = List.of("DAILY", "WEEKLY", "PERIOD LOCK", "AD-HOC");
    /** The web worksheet / sibling reports: none may show on Android. */
    public static final List<String> ACCOUNTANT_ITEMS = List.of(
            "Save Version", "Publish", "Lock", "Overages", "Export", "Trial Balance", "Bible Report",
            "Expand all", "Collapse all");

    public CostReportPage(AndroidDriver driver) {
        super(driver);
    }

    private WebElement displayed(String id) {
        try {
            for (WebElement e : driver.findElements(byId(id))) {
                if (e.isDisplayed()) return e;
            }
        } catch (WebDriverException ignored) {
        }
        return null;
    }

    private boolean shown(String id, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (displayed(id) != null) return true;
            pause(300);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    private String textOf(String id) {
        WebElement e = displayed(id);
        try {
            return e == null ? "" : String.valueOf(e.getText()).trim();
        } catch (WebDriverException x) {
            return "";
        }
    }

    // ---------------- host + tabs ----------------

    public boolean isOpen(Duration timeout) {
        return waitToolbarTitle("Cost Report", timeout) && shown("tabLayout", Duration.ofSeconds(5));
    }

    public List<String> tabTitles() {
        List<String> out = new ArrayList<>();
        try {
            WebElement tabs = driver.findElement(byId("tabLayout"));
            for (WebElement t : tabs.findElements(By.className("android.widget.TextView"))) {
                String s = t.getText();
                if (s != null && !s.isBlank()) out.add(s.trim());
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    public boolean openTab(String title) {
        try {
            WebElement tabs = driver.findElement(byId("tabLayout"));
            for (WebElement t : tabs.findElements(By.className("android.widget.TextView"))) {
                if (title.equalsIgnoreCase(String.valueOf(t.getText()).trim())) {
                    t.click();
                    pause(1200);
                    return true;
                }
            }
        } catch (WebDriverException ignored) {
        }
        return tapText(title);
    }

    // ---------------- Current CR ----------------

    /**
     * Waits for the live report: the WTD bar (loaded) or the error text. The tab
     * reloads up to three times right after opening, so settle a little after.
     */
    public boolean waitLiveLoaded(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (displayed("wtdBar") != null && displayed("progressBar") == null) {
                pause(2500); // the extra spinner-driven reloads
                if (displayed("wtdBar") != null && displayed("progressBar") == null) return true;
            }
            if (displayed("tvError") != null && displayed("progressBar") == null) return true;
            pause(700);
        }
        return false;
    }

    public String liveError() { return textOf("tvError"); }

    public boolean filtersShown() {
        return shown("filterBar", Duration.ofSeconds(3)) && shown("spCompany", Duration.ofSeconds(1))
                && shown("spBudget", Duration.ofSeconds(1)) && shown("spCurrency", Duration.ofSeconds(1));
    }

    /** Selected value of a filter spinner ({@code android:id/text1} inside it). */
    public String spinnerValue(String spinnerId) {
        WebElement sp = displayed(spinnerId);
        if (sp == null) return "";
        try {
            List<WebElement> t = sp.findElements(AppiumBy.id("android:id/text1"));
            return t.isEmpty() ? "" : String.valueOf(t.get(0).getText()).trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    /** Opens a filter's dropdown and returns its options (then closes it with back). */
    public List<String> spinnerOptions(String spinnerId) {
        List<String> out = new ArrayList<>();
        WebElement sp = displayed(spinnerId);
        if (sp == null) return out;
        try {
            sp.click();
            pause(1000);
            for (WebElement o : driver.findElements(AppiumBy.id("android:id/text1"))) {
                String s = o.getText();
                if (s != null && !s.isBlank() && !out.contains(s.trim())) out.add(s.trim());
            }
        } catch (WebDriverException ignored) {
        }
        back();
        return out;
    }

    /** Picks an option in a filter's dropdown. */
    public boolean pickSpinnerOption(String spinnerId, String option) {
        WebElement sp = displayed(spinnerId);
        if (sp == null) return false;
        try {
            sp.click();
            pause(1000);
            for (WebElement o : driver.findElements(AppiumBy.id("android:id/text1"))) {
                if (option.equals(String.valueOf(o.getText()).trim())) {
                    o.click();
                    pause(1500);
                    return true;
                }
            }
        } catch (WebDriverException ignored) {
        }
        back();
        return false;
    }

    public boolean wtdBarShown() {
        return shown("wtdBar", Duration.ofSeconds(3)) && hasText("WEEK TO DATE UP TO", Duration.ofSeconds(2));
    }

    public String wtdDate() { return textOf("btnWtdDay"); }

    /** Opens the system date picker from the WTD date; true if a picker with Cancel appeared. */
    public boolean openWtdPicker() {
        WebElement b = displayed("btnWtdDay");
        if (b == null) return false;
        try {
            b.click();
        } catch (WebDriverException e) {
            return false;
        }
        pause(1200);
        return present(AppiumBy.androidUIAutomator("new UiSelector().textMatches(\"(?i)cancel\")"), Duration.ofSeconds(5));
    }

    public void cancelPicker() {
        tap(AppiumBy.androidUIAutomator("new UiSelector().textMatches(\"(?i)cancel\")"), Duration.ofSeconds(3));
        pause(800);
    }

    /**
     * The Current CR table: {@code liveWebView} (CostReportLiveFragment). Some phones expose the WebView's
     * accessibility node without its resource-id (A001T, 23 Nov: {@code android.webkit.WebView}, no id, showing the
     * table), so a displayed WebView on this screen counts too.
     */
    public boolean liveTableShown() {
        if (shown("liveWebView", Duration.ofSeconds(3))) return true;
        try {
            for (WebElement w : driver.findElements(By.className("android.webkit.WebView"))) {
                if (w.isDisplayed() && w.getRect().getHeight() > 200) return true;
            }
        } catch (WebDriverException ignored) {
        }
        return false;
    }

    public boolean unallocatedBannerShown() {
        return shown("unallocatedBanner", Duration.ofSeconds(1));
    }

    public boolean openFullscreen() {
        WebElement b = displayed("btnFullscreen");
        if (b == null) return false;
        try {
            b.click();
        } catch (WebDriverException e) {
            return false;
        }
        return shown("fsWebView", Duration.ofSeconds(10));
    }

    public boolean fullscreenOpen() {
        return shown("fsWebView", Duration.ofSeconds(2));
    }

    public boolean isLandscape() {
        try {
            return driver.getOrientation() == ScreenOrientation.LANDSCAPE;
        } catch (WebDriverException e) {
            var s = driver.manage().window().getSize();
            return s.getWidth() > s.getHeight();
        }
    }

    public boolean closeFullscreen() {
        if (!tap(byId("btnClose"), Duration.ofSeconds(4)) && !tapText("Close")) return false;
        pause(1500);
        return !fullscreenOpen();
    }

    // ---------------- Posted CRs ----------------

    /** Waits for the posted list: rows or the empty / error state. */
    public boolean waitPostedLoaded(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (!postedRows().isEmpty() || displayed("tvEmpty") != null) return true;
            pause(700);
        }
        return false;
    }

    public String postedEmptyText() {
        return textOf("tvEmpty") + (textOf("tvEmptySubtitle").isEmpty() ? "" : " · " + textOf("tvEmptySubtitle"));
    }

    /** One visible Posted CRs row. */
    public record PostedRow(String cadence, String title, String period, String posted, String ledger, String by) {
    }

    public List<PostedRow> postedRows() {
        List<PostedRow> out = new ArrayList<>();
        try {
            for (WebElement card : driver.findElements(By.xpath(
                    "//*[@resource-id='" + driver.getCurrentPackage() + ":id/tvCadence']/ancestor::*[@clickable='true'][1]"))) {
                out.add(new PostedRow(child(card, "tvCadence"), child(card, "tvTitle"), child(card, "tvPeriod"),
                        child(card, "tvPosted"), child(card, "tvLedger"), child(card, "tvBy")));
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    private String child(WebElement card, String id) {
        try {
            List<WebElement> e = card.findElements(byId(id));
            return e.isEmpty() ? "" : String.valueOf(e.get(0).getText()).trim();
        } catch (WebDriverException x) {
            return "";
        }
    }

    /** Opens the n-th visible posted row (0-based). */
    public boolean openPostedRow(int index) {
        try {
            List<WebElement> cards = driver.findElements(By.xpath(
                    "//*[@resource-id='" + driver.getCurrentPackage() + ":id/tvCadence']/ancestor::*[@clickable='true'][1]"));
            if (index >= cards.size()) return false;
            cards.get(index).click();
        } catch (WebDriverException e) {
            return false;
        }
        return waitToolbarTitle("Posted Cost Report", Duration.ofSeconds(10));
    }

    public void pullToRefresh() {
        swipeDown();
        pause(2500);
    }

    // ---------------- posted detail ----------------

    public boolean waitDetailLoaded(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (shown("content", Duration.ZERO) && displayed("metaCadence") != null) return true;
            if (displayed("tvError") != null) return true;
            pause(600);
        }
        return false;
    }

    public String detailError() { return textOf("tvError"); }

    public String detailTitle() { return textOf("tvTitle"); }

    public String postNote() { return textOf("tvPostNote"); }

    public String footerMeta() {
        scrollToId("tvFooterMeta");
        return textOf("tvFooterMeta");
    }

    /** A meta row's label and value, e.g. meta("metaPeriod") → ["PERIOD", "1 Nov 2026 → 7 Nov 2026"]. */
    public String[] meta(String includeId) {
        String pkg = driver.getCurrentPackage();
        try {
            String base = "//*[@resource-id='" + pkg + ":id/" + includeId + "']";
            String label = driver.findElement(By.xpath(base + "//*[@resource-id='" + pkg + ":id/tvLabel']")).getText();
            String value = driver.findElement(By.xpath(base + "//*[@resource-id='" + pkg + ":id/tvValue']")).getText();
            return new String[]{String.valueOf(label).trim(), String.valueOf(value).trim()};
        } catch (WebDriverException e) {
            return new String[]{"", ""};
        }
    }

    public boolean viewReport() {
        scrollToId("btnViewReport");
        if (!tap(byId("btnViewReport"), Duration.ofSeconds(4))) return false;
        return shown("fsWebView", Duration.ofSeconds(10));
    }
}
