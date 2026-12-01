package com.zillit.automation.pages;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.By;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.PointerInput;
import org.openqa.selenium.interactions.Sequence;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Base for screens WITHOUT resource ids — the Jetpack Compose screens (no
 * testTag, no {@code testTagsAsResourceId}) and the Account Hub screens built in
 * code from plain Views (Payroll, Time Card). UiAutomator2 only sees each node's
 * visible TEXT and its contentDescription there, so every locator here is one of
 * those two.
 *
 * Text nodes surface as {@code android.widget.TextView}, text fields as
 * {@code android.widget.EditText}, scroll containers as {@code scrollable=true}
 * (so {@code UiScrollable} works). Snackbars are in the tree (readable); Android
 * Toasts are not on Android 12+.
 */
public abstract class TextScreenPage extends BasePage {

    protected TextScreenPage(AndroidDriver driver) {
        super(driver);
    }

    // ---------------- locators ----------------

    /**
     * A string → the body of a UiSelector string literal. The UiAutomator2 server's parser
     * (appium-uiautomator2-server UiExpressionParser.coerceArgToType) un-escapes ONLY {@code \"};
     * every other backslash reaches UiSelector as typed. So only quotes are escaped here. Doubling
     * backslashes, as this did until 23 Nov, made every regex with {@code \d} / {@code \S} /
     * {@code \Q…\E} look for a literal backslash and match nothing (QA run 2026-11-23_180808:
     * {@code WEEK \d{1,2}} 476 misses with "WEEK 48" on screen, and screenTexts() read no text).
     */
    protected static String q(String s) {
        return s.replace("\"", "\\\"");
    }

    /** Java regex → UiSelector regex literal (UiSelector uses java.util.regex too; see {@link #q}). */
    protected static String rx(String regex) {
        return q(regex);
    }

    protected By text(String exact) {
        return AppiumBy.androidUIAutomator("new UiSelector().text(\"" + q(exact) + "\")");
    }

    protected By textContains(String part) {
        return AppiumBy.androidUIAutomator("new UiSelector().textContains(\"" + q(part) + "\")");
    }

    protected By textMatches(String regex) {
        return AppiumBy.androidUIAutomator("new UiSelector().textMatches(\"" + rx(regex) + "\")");
    }

    protected By desc(String exact) {
        return AppiumBy.androidUIAutomator("new UiSelector().description(\"" + q(exact) + "\")");
    }

    protected By descMatches(String regex) {
        return AppiumBy.androidUIAutomator("new UiSelector().descriptionMatches(\"" + rx(regex) + "\")");
    }

    /** Case-insensitive exact text, e.g. {@code ci("Submit")} → "(?i)\QSubmit\E". */
    protected static String ci(String exact) {
        return "(?i)" + Pattern.quote(exact);
    }

    // ---------------- presence ----------------

    protected boolean present(By by, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            try {
                if (!driver.findElements(by).isEmpty()) return true;
            } catch (WebDriverException ignored) {
            }
            pause(300);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    public boolean hasText(String exact, Duration timeout) { return present(text(exact), timeout); }

    public boolean hasText(String exact) { return hasText(exact, Duration.ofSeconds(4)); }

    public boolean hasTextContaining(String part, Duration timeout) { return present(textContains(part), timeout); }

    public boolean hasTextMatching(String regex, Duration timeout) { return present(textMatches(regex), timeout); }

    public boolean hasDesc(String exact, Duration timeout) { return present(desc(exact), timeout); }

    /** True when any of the exact texts is on screen (polls them together). */
    public boolean hasAnyText(Duration timeout, String... exact) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            for (String t : exact) {
                if (present(text(t), Duration.ZERO)) return true;
            }
            pause(300);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** Waits until the text is gone (e.g. a loading line). True if it went within the timeout. */
    public boolean waitTextGone(String part, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (!present(textContains(part), Duration.ZERO)) return true;
            pause(500);
        }
        return false;
    }

    /** First on-screen text matching the regex, or "" (e.g. read "WEEK 46"). */
    public String firstTextMatching(String regex) {
        try {
            List<WebElement> els = driver.findElements(textMatches(regex));
            if (!els.isEmpty()) {
                String t = els.get(0).getText();
                return t == null ? "" : t.trim();
            }
        } catch (WebDriverException ignored) {
        }
        return "";
    }

    /** Every non-empty text on screen now, top to bottom as the tree lists them. */
    public List<String> screenTexts() {
        List<String> out = new ArrayList<>();
        try {
            for (WebElement e : driver.findElements(textMatches("(?s).*\\S.*"))) {
                String t = e.getText();
                if (t != null && !t.isBlank()) out.add(t.trim());
            }
        } catch (WebDriverException ignored) {
        }
        if (out.isEmpty()) {
            // Belt and braces: never report "no text" off one locator (QA run 2026-11-23: the regex above was
            // mis-escaped and every screen read empty). The XPath walks the same tree without a regex.
            try {
                for (WebElement e : driver.findElements(By.xpath("//*[string-length(normalize-space(@text)) > 0]"))) {
                    String t = e.getText();
                    if (t != null && !t.isBlank()) out.add(t.trim());
                }
            } catch (WebDriverException ignored) {
            }
        }
        return out;
    }

    /** Short one-line summary of the screen for assertion messages. */
    public String describeScreen() {
        List<String> t = screenTexts();
        String joined = String.join(" | ", t.subList(0, Math.min(t.size(), 25)));
        return joined.isEmpty() ? "<no text on screen>" : joined;
    }

    // ---------------- actions ----------------

    protected boolean tap(By by, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            try {
                List<WebElement> els = driver.findElements(by);
                if (!els.isEmpty()) {
                    els.get(0).click();
                    pause(700);
                    return true;
                }
            } catch (WebDriverException ignored) {
            }
            pause(300);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    public boolean tapText(String exact) { return tap(text(exact), Duration.ofSeconds(6)); }

    public boolean tapTextContaining(String part) { return tap(textContains(part), Duration.ofSeconds(6)); }

    public boolean tapTextMatching(String regex) { return tap(textMatches(regex), Duration.ofSeconds(6)); }

    public boolean tapDesc(String exact) { return tap(desc(exact), Duration.ofSeconds(6)); }

    /** Scrolls the first scrollable container until the exact text shows, then taps it. */
    public boolean scrollToAndTap(String exact) {
        scrollToText(exact);
        return tapText(exact);
    }

    /** Scrolls the first scrollable container until a node with the exact text is in view. */
    public boolean scrollToText(String exact) {
        if (present(text(exact), Duration.ofMillis(500))) return true;
        try {
            driver.findElement(AppiumBy.androidUIAutomator(
                    "new UiScrollable(new UiSelector().scrollable(true)).setMaxSearchSwipes(12)"
                            + ".scrollIntoView(new UiSelector().text(\"" + q(exact) + "\"))"));
            // scrollIntoView's element can come back although the text isn't there (24 Nov r9 / r11, ATC-05: "+ Assign" read as
            // found while the page held none), so the text itself is looked for once the scroll has stopped.
            if (present(text(exact), Duration.ofMillis(800))) return true;
        } catch (WebDriverException ignored) {
            // nested scroll containers confuse UiScrollable
        }
        // Fallback: manual swipes (also when UiScrollable scrolled the wrong container, e.g. the week's day strip).
        for (int i = 0; i < 8; i++) {
            swipeUp();
            if (present(text(exact), Duration.ofMillis(400))) return true;
        }
        return false;
    }

    /** Scrolls until a node whose text matches the regex is in view. */
    public boolean scrollToTextMatching(String regex) {
        if (present(textMatches(regex), Duration.ofMillis(500))) return true;
        for (int i = 0; i < 10; i++) {
            swipeUp();
            if (present(textMatches(regex), Duration.ofMillis(400))) return true;
        }
        return false;
    }

    /** All texts while scrolling the screen top → bottom (deduped, in order). */
    public List<String> screenTextsScrolled(int maxSwipes) {
        LinkedHashSet<String> seen = new LinkedHashSet<>(screenTexts());
        int stable = 0;
        for (int i = 0; i < maxSwipes && stable < 2; i++) {
            int before = seen.size();
            swipeUp();
            seen.addAll(screenTexts());
            stable = seen.size() == before ? stable + 1 : 0;
        }
        return new ArrayList<>(seen);
    }

    /** The EditText fields on screen now (Compose TextFields). */
    protected List<WebElement> fields() {
        try {
            return driver.findElements(By.className("android.widget.EditText"));
        } catch (WebDriverException e) {
            return List.of();
        }
    }

    /**
     * Types into the text field whose current text, hint or label equals/contains
     * {@code labelOrHint}; falls back to the field that follows a label TextView.
     */
    public boolean typeInField(String labelOrHint, String value) {
        WebElement f = findField(labelOrHint);
        if (f == null) return false;
        try {
            f.click();
            f.clear();
            if (!value.isEmpty()) {
                try {
                    f.sendKeys(value);
                } catch (WebDriverException stale) {
                    // Clearing can redraw the field, so the old node goes stale (24 Nov, AAH-25: Contact Person cleared,
                    // nothing typed). Type into the focused field, which is the one just cleared.
                    driver.findElement(AppiumBy.androidUIAutomator(
                            "new UiSelector().className(\"android.widget.EditText\").focused(true)")).sendKeys(value);
                }
            }
            hideKeyboard();
            pause(400);
            return true;
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** Types into the n-th (0-based) EditText on screen. */
    public boolean typeInFieldIndex(int index, String value) {
        List<WebElement> fs = fields();
        if (index >= fs.size()) return false;
        try {
            WebElement f = fs.get(index);
            f.click();
            f.clear();
            if (!value.isEmpty()) f.sendKeys(value);
            hideKeyboard();
            pause(400);
            return true;
        } catch (WebDriverException e) {
            return false;
        }
    }

    protected WebElement findField(String labelOrHint) {
        String sel = "new UiSelector().className(\"android.widget.EditText\").textContains(\"" + q(labelOrHint) + "\")";
        try {
            List<WebElement> byHint = driver.findElements(AppiumBy.androidUIAutomator(sel));
            if (!byHint.isEmpty()) return byHint.get(0);
        } catch (WebDriverException ignored) {
        }
        try {
            // A Compose OutlinedTextField's label is a child text of the EditText node.
            List<WebElement> withLabel = driver.findElements(AppiumBy.androidUIAutomator(
                    "new UiSelector().className(\"android.widget.EditText\")"
                            + ".childSelector(new UiSelector().textContains(\"" + q(labelOrHint) + "\"))"));
            if (!withLabel.isEmpty()) {
                // childSelector returns the child; walk to its EditText ancestor.
                List<WebElement> parents = driver.findElements(By.xpath(
                        "//android.widget.EditText[.//*[contains(@text,'" + labelOrHint.replace("'", "") + "')]]"));
                if (!parents.isEmpty()) return parents.get(0);
            }
        } catch (WebDriverException ignored) {
        }
        try {
            // Label TextView immediately followed by an EditText.
            List<WebElement> after = driver.findElements(By.xpath(
                    "//*[@text='" + labelOrHint.replace("'", "") + "']/following::android.widget.EditText[1]"));
            if (!after.isEmpty()) return after.get(0);
        } catch (WebDriverException ignored) {
        }
        return null;
    }

    /** Current text of the field found by label/hint ("" when not found). */
    public String fieldText(String labelOrHint) {
        WebElement f = findField(labelOrHint);
        try {
            return f == null ? "" : String.valueOf(f.getText());
        } catch (WebDriverException e) {
            return "";
        }
    }

    /** Is the node with this exact text enabled? (Compose maps enabled → AccessibilityNodeInfo.enabled.) */
    public boolean isEnabled(String exact) {
        try {
            // A Compose Button merges its label; the clickable ancestor carries "enabled".
            List<WebElement> clickable = driver.findElements(By.xpath(
                    "//*[@clickable='true'][.//*[@text='" + exact.replace("'", "") + "'] or @text='"
                            + exact.replace("'", "") + "']"));
            if (!clickable.isEmpty()) return Boolean.parseBoolean(clickable.get(0).getAttribute("enabled"));
            List<WebElement> els = driver.findElements(text(exact));
            return !els.isEmpty() && els.get(0).isEnabled();
        } catch (WebDriverException e) {
            return false;
        }
    }

    public void back() {
        try {
            driver.navigate().back();
        } catch (WebDriverException ignored) {
        }
        pause(900);
    }

    // ---------------- shared Account Hub toolbar (custom_toolbar.xml) ----------------

    /** The shared toolbar's title ({@code headerText}), or "" when the screen has none. */
    public String toolbarTitle() {
        try {
            List<WebElement> els = driver.findElements(byId("headerText"));
            for (WebElement e : els) {
                if (e.isDisplayed()) return String.valueOf(e.getText()).trim();
            }
        } catch (WebDriverException ignored) {
        }
        return "";
    }

    /** Waits for the toolbar title to read {@code title} (case-insensitive). */
    public boolean waitToolbarTitle(String title, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (toolbarTitle().equalsIgnoreCase(title)) return true;
            pause(400);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** The toolbar's back arrow ({@code backBtn}, content-desc "Back"); system back as fallback. */
    public void toolbarBack() {
        if (!tap(byId("backBtn"), Duration.ofSeconds(2)) && !tapDesc("Back")) back();
        pause(800);
    }

    /** Waits until no bare ProgressBar is on screen (the Account Hub screens' only loading sign). */
    public boolean waitNoSpinner(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        pause(600);
        while (System.currentTimeMillis() < deadline) {
            try {
                boolean spinning = driver.findElements(By.className("android.widget.ProgressBar")).stream()
                        .anyMatch(e -> {
                            try { return e.isDisplayed(); } catch (WebDriverException x) { return false; }
                        });
                if (!spinning) return true;
            } catch (WebDriverException ignored) {
                return true;
            }
            pause(500);
        }
        return false;
    }

    // ---------------- framework dialogs ----------------

    /** AlertDialog buttons: button1 = positive, button2 = negative, button3 = neutral. */
    public boolean tapDialogButton(String text) {
        // Never "Yes" on Zillit's "leave the project?" (a stray tap on Settings → Leave This Project): No instead.
        if (text.equalsIgnoreCase("Yes")) com.zillit.automation.core.LeaveGuard.refuseIfShown(driver, "tapDialogButton(\"Yes\")");
        for (String id : new String[]{"android:id/button1", "android:id/button2", "android:id/button3"}) {
            try {
                for (WebElement b : driver.findElements(AppiumBy.id(id))) {
                    if (text.equalsIgnoreCase(String.valueOf(b.getText()).trim())) {
                        b.click();
                        pause(900);
                        return true;
                    }
                }
            } catch (WebDriverException ignored) {
            }
        }
        return tapText(text);
    }

    public boolean dialogShown(String title, Duration timeout) {
        return hasText(title, timeout);
    }

    /**
     * Sets the framework 24-hour TimePickerDialog: switches to keyboard input
     * (toggle_mode), types hour + minute, OK. Returns false if no picker is open.
     */
    public boolean setPickerTime(int hour, int minute) {
        if (!present(AppiumBy.id("android:id/button1"), Duration.ofSeconds(5))) return false;
        tap(AppiumBy.id("android:id/toggle_mode"), Duration.ofSeconds(2));
        pause(500);
        try {
            List<WebElement> h = driver.findElements(AppiumBy.id("android:id/input_hour"));
            List<WebElement> m = driver.findElements(AppiumBy.id("android:id/input_minute"));
            if (h.isEmpty() || m.isEmpty()) return false;
            h.get(0).clear();
            h.get(0).sendKeys(String.format("%02d", hour));
            m.get(0).clear();
            m.get(0).sendKeys(String.format("%02d", minute));
        } catch (WebDriverException e) {
            return false;
        }
        hideKeyboard();
        return tap(AppiumBy.id("android:id/button1"), Duration.ofSeconds(3));
    }

    // ---------------- position helpers (screens without ids) ----------------

    /** Element bounds of the first node with this exact text, or null. */
    protected org.openqa.selenium.Rectangle rectOf(By by) {
        try {
            List<WebElement> els = driver.findElements(by);
            return els.isEmpty() ? null : els.get(0).getRect();
        } catch (WebDriverException e) {
            return null;
        }
    }

    /**
     * Texts whose vertical centre lies between two anchor texts (exclusive) —
     * e.g. everything on Monday's card between "MON" and "TUE".
     */
    public List<String> textsBetween(By top, By bottom) {
        List<String> out = new ArrayList<>();
        org.openqa.selenium.Rectangle a = rectOf(top);
        if (a == null) return out;
        org.openqa.selenium.Rectangle b = bottom == null ? null : rectOf(bottom);
        int y0 = a.getY() - a.getHeight();
        int y1 = b == null ? Integer.MAX_VALUE : b.getY() - 4;
        try {
            for (WebElement e : driver.findElements(textMatches("(?s).*\\S.*"))) {
                org.openqa.selenium.Rectangle r = e.getRect();
                int mid = r.getY() + r.getHeight() / 2;
                if (mid >= y0 && mid < y1) out.add(String.valueOf(e.getText()).trim());
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    /**
     * Taps the icon-only control (a text-less clickable FrameLayout / ImageView)
     * on the same row as {@code rowText}, right of it — switches, chevrons.
     */
    public boolean tapIconRightOf(String rowText) {
        org.openqa.selenium.Rectangle t = rectOf(text(rowText));
        if (t == null) t = rectOf(textContains(rowText));
        if (t == null) return false;
        int mid = t.getY() + t.getHeight() / 2;
        WebElement best = null;
        try {
            for (WebElement e : driver.findElements(By.xpath(
                    "//android.widget.FrameLayout[not(@text) or @text=''] | //android.widget.ImageView"))) {
                org.openqa.selenium.Rectangle r = e.getRect();
                if (r.getX() > t.getX() + t.getWidth() / 2 && r.getY() <= mid && mid <= r.getY() + r.getHeight()
                        && r.getWidth() < 400) {
                    if (best == null || r.getX() > best.getRect().getX()) best = e;
                }
            }
            if (best == null) return false;
            org.openqa.selenium.Rectangle r = best.getRect();
            tapAt(r.getX() + r.getWidth() / 2, r.getY() + r.getHeight() / 2);
            return true;
        } catch (WebDriverException e) {
            return false;
        }
    }

    // ---------------- gestures ----------------

    public void swipeUp() {
        Dimension s = driver.manage().window().getSize();
        swipe(s.getWidth() / 2, (int) (s.getHeight() * 0.72), s.getWidth() / 2, (int) (s.getHeight() * 0.32));
    }

    public void swipeDown() {
        Dimension s = driver.manage().window().getSize();
        swipe(s.getWidth() / 2, (int) (s.getHeight() * 0.32), s.getWidth() / 2, (int) (s.getHeight() * 0.72));
    }

    public void scrollToTop() {
        for (int i = 0; i < 6; i++) swipeDown();
    }

    protected void swipe(int x1, int y1, int x2, int y2) {
        PointerInput finger = new PointerInput(PointerInput.Kind.TOUCH, "finger");
        Sequence seq = new Sequence(finger, 1);
        seq.addAction(finger.createPointerMove(Duration.ZERO, PointerInput.Origin.viewport(), x1, y1));
        seq.addAction(finger.createPointerDown(0));
        seq.addAction(finger.createPointerMove(Duration.ofMillis(350), PointerInput.Origin.viewport(), x2, y2));
        seq.addAction(finger.createPointerUp(0));
        try {
            driver.perform(Collections.singletonList(seq));
        } catch (WebDriverException ignored) {
        }
        pause(500);
    }

    /** Taps at the centre of an element's bounds (for icon-only nodes found by position). */
    protected void tapAt(int x, int y) {
        PointerInput finger = new PointerInput(PointerInput.Kind.TOUCH, "finger");
        Sequence seq = new Sequence(finger, 1);
        seq.addAction(finger.createPointerMove(Duration.ZERO, PointerInput.Origin.viewport(), x, y));
        seq.addAction(finger.createPointerDown(0));
        seq.addAction(finger.createPointerUp(0));
        try {
            driver.perform(Collections.singletonList(seq));
        } catch (WebDriverException ignored) {
        }
        pause(700);
    }

    protected static void pause(long ms) {
        if (ms <= 0) return;
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
