package com.zillit.automation.pages;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.By;
import org.openqa.selenium.Rectangle;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Tools → TIME CARD (Account Hub's Time Card tool), all roles. Plain Views built in
 * code — NO resource ids or content-descs in the bodies (only the shared toolbar:
 * headerText / backBtn "Back"), and every tap rebuilds the screen, so this page
 * re-finds by TEXT on every step. Map: android-map-timecard.md (origin/development,
 * 21 Nov 2026).
 *
 * <ul>
 *   <li><b>Hub</b> "Time Card" = Daily Login (headline, Log In / Log Out, "Show
 *       time" switches, location switches) + a "Menu" pill.</li>
 *   <li><b>Menu</b>: "Weekly Time Card" (everyone), "Approval Queue" (approver),
 *       "Assigned Time Card" (completer). Role flags are captured when Menu is
 *       tapped — wait for the hub to load first.</li>
 *   <li><b>Weekly Time Card</b>: History / Review Inbox cards, the week range
 *       "d MMM – d MMM yyyy" with icon-only ‹ ›, seven day cards (MON … SUN, type
 *       pill "… ▾"), NOTES, completer card (+ Assign / Unassign), bottom bar
 *       (Save / "Submit week" or the status). Opening a week with no time card
 *       CREATES its draft; opening also pre-fills from the production report
 *       (unsaved — Back then asks Save / Discard / Cancel).</li>
 *   <li><b>History</b> lists the owner's weeks (deal-schedule placeholders too);
 *       a week card → "View Full Time Card" opens that week directly (used to
 *       reach earlier weeks without stepping through — and drafting — every week
 *       in between).</li>
 *   <li><b>Approval Queue</b>, <b>Review Inbox</b>, <b>Assigned Time Cards</b> /
 *       the completer editor "Assigned · {name}".</li>
 * </ul>
 */
public class TimecardPage extends TextScreenPage {

    /** Tools row labels to try (server label; labels.json timecard_label = "Timecard"). */
    public static final String[] TOOL_NAMES = {"Timecard", "Time Card", "Time Cards"};
    public static final String[] DOW = {"MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"};
    public static final String RANGE_RX = "\\d{1,2} \\w{3} – \\d{1,2} \\w{3} \\d{4}";

    public TimecardPage(AndroidDriver driver) {
        super(driver);
    }

    // ================================================================ labels

    /** "9 Nov – 15 Nov 2026" for a week starting at {@code startMs} (UTC), as Weekly / History / Assigned print it. */
    public static String weekRange(long startMs) {
        ZonedDateTime a = Instant.ofEpochMilli(startMs).atZone(ZoneOffset.UTC);
        ZonedDateTime b = a.plusDays(6);
        return DateTimeFormatter.ofPattern("d MMM", Locale.UK).format(a) + " – "
                + DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK).format(b);
    }

    /** The Approval Queue / Review Inbox range drops the start month: "9 – 15 Nov 2026" (same month). */
    public static String shortWeekRange(long startMs) {
        ZonedDateTime a = Instant.ofEpochMilli(startMs).atZone(ZoneOffset.UTC);
        ZonedDateTime b = a.plusDays(6);
        if (a.getMonth() != b.getMonth()) return weekRange(startMs);
        return a.getDayOfMonth() + " – " + DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK).format(b);
    }

    /** "17 Nov" for day {@code index} (0 = Monday) of the week. */
    public static String dayDate(long startMs, int index) {
        return DateTimeFormatter.ofPattern("d MMM", Locale.UK)
                .format(Instant.ofEpochMilli(startMs).atZone(ZoneOffset.UTC).plusDays(index));
    }

    // ================================================================ hub

    public boolean isHub(Duration timeout) {
        return waitToolbarTitle("Time Card", timeout);
    }

    /** The hub has loaded its metadata when "Show time" (or the no-clock-in line) shows. */
    public boolean waitHubLoaded(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            dismissNoDealDialog();
            if (hasText("Show time", Duration.ZERO) || hasTextContaining("No clock-in needed today", Duration.ZERO)) {
                return true;
            }
            pause(700);
        }
        return false;
    }

    /** First-entry "No active deal memo" dialog (once per project per install) → "Got it". */
    public void dismissNoDealDialog() {
        if (hasText("No active deal memo", Duration.ZERO) && hasText("Got it", Duration.ZERO)) {
            tapDialogButton("Got it");
        }
    }

    public boolean noDealBannerShown() {
        return hasText("No active deal memo", Duration.ofSeconds(1));
    }

    public String hubHeadline() {
        for (String h : new String[]{"Day complete", "Logged in", "Logged out", "Log in or log out"}) {
            // "Logged in" is also the disabled button's text; the headline is the larger
            // line above the rows, so check "Day complete" first and fall through.
            if (hasText(h, Duration.ZERO)) return h;
        }
        return "";
    }

    public boolean loginRowsShown() {
        return hasAnyText(Duration.ofSeconds(2), "Log In", "Logged in")
                && hasAnyText(Duration.ofSeconds(1), "Log Out", "Logged out");
    }

    public boolean noClockInToday() {
        return hasTextContaining("No clock-in needed today", Duration.ofSeconds(1));
    }

    /**
     * Turns the default "location on at login" mode OFF before logging in (the
     * iOS kit's privacy-first choice): tapping an ON switch sets mode off. State
     * is local and resets on every hub entry.
     */
    public boolean turnLocationOff() {
        return tapIconRightOf("Turn location on when login and turn off when I logout");
    }

    public boolean logIn() { return tapText("Log In"); }

    public boolean logOut() { return tapText("Log Out"); }

    /** The post-login/-logout result dialog ("Login recorded" / "Logout recorded") → "Got it". */
    public boolean resultDialog(String title, Duration timeout) {
        boolean shown = hasText(title, timeout) && hasText("Got it", Duration.ofSeconds(2));
        if (shown) tapDialogButton("Got it");
        return shown;
    }

    /** Declines a system location prompt if one appears anyway (privacy first). */
    public void declineLocationPrompt() {
        tap(AppiumBy.androidUIAutomator("new UiSelector().textMatches(\"(?i)(don.t allow|deny)\")"), Duration.ofSeconds(3));
    }

    public boolean openMenu() {
        if (!tapText("Menu")) return false;
        return waitToolbarTitle("Menu", Duration.ofSeconds(10));
    }

    public List<String> menuRows() {
        List<String> out = new ArrayList<>();
        for (String r : new String[]{"Weekly Time Card", "Approval Queue", "Assigned Time Card"}) {
            if (hasText(r, Duration.ofSeconds(1))) out.add(r);
        }
        return out;
    }

    // ================================================================ weekly

    /** Menu → Weekly Time Card, loaded (spinner gone, the week's range shown). */
    public boolean openWeekly() {
        if (!tapText("Weekly Time Card")) return false;
        if (!waitToolbarTitle("Weekly Time Card", Duration.ofSeconds(15))) return false;
        return waitWeekLoaded(Duration.ofSeconds(45));
    }

    public boolean waitWeekLoaded(Duration timeout) {
        if (!hasTextMatching(RANGE_RX, timeout)) return false;
        waitNoSpinner(Duration.ofSeconds(30));
        pause(1500); // auto-fill from the report lands right after the load
        return true;
    }

    public String weekRangeShown() { return firstTextMatching(RANGE_RX); }

    /** "Unsaved changes" (Back / week switch) → Discard, so nothing auto-filled is written. */
    public boolean discardIfPrompted() {
        if (hasText("Unsaved changes", Duration.ofSeconds(2))) return tapDialogButton("Discard");
        return false;
    }

    /** Leaves Weekly without saving pre-filled values. */
    public void leaveWeeklyDiscarding() {
        toolbarBack();
        discardIfPrompted();
    }

    public boolean hasUnsavedEdits() {
        return hasText("Save", Duration.ofSeconds(1)) || hasText("Saving…", Duration.ZERO);
    }

    public boolean dayCardsShown() {
        int found = 0;
        for (String d : DOW) {
            if (hasText(d, Duration.ofMillis(300)) || scrollToText(d)) found++;
        }
        scrollToTop();
        return found == 7;
    }

    /**
     * Opens a specific (earlier) week via Weekly's History card → the week card →
     * "View Full Time Card" — no stepping through, and drafting, the weeks between.
     * Returns false when History doesn't list the week (no deal covering it).
     */
    public boolean openWeekViaHistory(long startMs) {
        String range = weekRange(startMs);
        // 24 Nov r12, ATC-50: Time Card was left on its MENU (after the week picker looked at a week), so "History" wasn't
        // there to tap. From MENU, "Weekly Time Card" first.
        if (!hasText("History", Duration.ofSeconds(2)) && hasText("Weekly Time Card", Duration.ofSeconds(1)) && hasText("MENU", Duration.ZERO)) {
            tapText("Weekly Time Card");
            waitToolbarTitle("Weekly Time Card", Duration.ofSeconds(15));
            waitWeekLoaded(Duration.ofSeconds(45));
        }
        scrollToTop();
        if (!tapText("History")) return false;
        if (!waitToolbarTitle("History", Duration.ofSeconds(15))) return false;
        waitNoSpinner(Duration.ofSeconds(30));
        tapText("All");
        if (!scrollToText(range)) {
            // 24 Nov r14, ATC-05: the list stood on 28 Sep – 18 Oct and "26 Oct – 1 Nov 2026" wasn't reached (ATC-02 / 03 had
            // opened the same week). From the top again, more swipes.
            scrollToTop();
            boolean seen = false;
            for (int i = 0; i < 25 && !seen; i++) {
                seen = hasText(range, Duration.ofMillis(400));
                if (!seen) swipeUp();
            }
            if (!seen) return false;
        }
        if (!tapText(range)) return false;
        pause(1000);
        if (!scrollToText("View Full Time Card")) return false;
        // The expanded card's button is the one right below our range.
        Rectangle r = rectOf(text(range));
        WebElement btn = null;
        try {
            for (WebElement b : driver.findElements(text("View Full Time Card"))) {
                if (r == null || b.getRect().getY() > r.getY()) { btn = b; break; }
            }
            if (btn == null) return false;
            btn.click();
        } catch (WebDriverException e) {
            return false;
        }
        if (!waitToolbarTitle("Weekly Time Card", Duration.ofSeconds(15))) return false;
        return waitWeekLoaded(Duration.ofSeconds(45)) && range.equals(weekRangeShown());
    }

    /** Status shown by the bottom bar: "Submit week" when draft/rejected, else the status text. */
    public String bottomStatus() {
        if (hasText("Submit week", Duration.ofSeconds(1))) return "Submit week";
        for (String s : new String[]{"Awaiting approval", "Submitted", "Approved", "Final approved", "Locked", "Paid",
                "Rejected", "Queried", "Pending"}) {
            if (hasText(s, Duration.ZERO)) return s;
        }
        return "";
    }

    /** The person card's status pill text (Draft / Submitted / Awaiting approval / Approved / Rejected …). */
    public boolean statusIs(String status) {
        if (hasText(status, Duration.ofSeconds(3))) return true;
        // The person card with the pill sits at the top; a check made further down the week didn't see it (24 Nov r13, ATC-52).
        scrollToTop();
        return hasText(status, Duration.ofSeconds(3));
    }

    public boolean lockedBannerShown() {
        return hasTextContaining("and locked — it can no longer be edited", Duration.ofSeconds(3));
    }

    private By dowText(String dow) { return text(dow); }

    /** Texts on one day card (between its DOW label and the next day's). */
    public List<String> dayCardTexts(String dow) {
        scrollToText(dow);
        int i = java.util.Arrays.asList(DOW).indexOf(dow);
        By next = i < 6 ? dowText(DOW[i + 1]) : textMatches("ALLOWANCES, RENTALS & EXTRAS");
        if (rectOf(next) == null) {
            swipeUp();
            scrollToText(dow);
        }
        return textsBetween(dowText(dow), rectOf(next) == null ? null : next);
    }

    /** The day card's type pill element ("SWD ▾", "— ▾" …) — the "▾" text closest below the DOW label. */
    private WebElement dayTypePill(String dow) {
        scrollToText(dow);
        Rectangle d = rectOf(dowText(dow));
        if (d == null) return null;
        WebElement best = null;
        int bestDy = Integer.MAX_VALUE;
        try {
            for (WebElement e : driver.findElements(textMatches(".*▾\\s*$"))) {
                int dy = Math.abs(e.getRect().getY() - d.getY());
                if (dy < bestDy && dy < 160) { bestDy = dy; best = e; }
            }
        } catch (WebDriverException ignored) {
        }
        return best;
    }

    public String dayType(String dow) {
        WebElement p = dayTypePill(dow);
        try {
            return p == null ? "" : String.valueOf(p.getText()).replace("▾", "").trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    /**
     * Sets a day type through the (non-cancelable) day-type sheet. {@code code} is
     * the type code ("SWD", "REST" …) and {@code label} its friendly label ("SWD",
     * "Day-Off"); rows read "{label}  ·  {CODE}" under DEAL TYPES or the label
     * under OTHER TYPES. Buffered: needs Save.
     */
    public boolean setDayType(String dow, String code, String label) {
        WebElement pill = dayTypePill(dow);
        if (pill == null) return false;
        try {
            pill.click();
        } catch (WebDriverException e) {
            return false;
        }
        if (!hasTextContaining("Day type", Duration.ofSeconds(6))) return false;
        String rx = "(" + java.util.regex.Pattern.quote(label) + "|.*  ·  " + code + ")";
        if (!scrollToTextMatching(rx) || !tapTextMatching(rx)) {
            tapText("✕");
            return false;
        }
        pause(1200);
        return true;
    }

    /** Opens a (non-rest) day's detail page by tapping its card. */
    public boolean openDay(String dow, String date) {
        scrollToText(dow);
        if (!tapText(dow)) return false;
        return hasText(dow + " " + date, Duration.ofSeconds(8)) || hasText("MY CALL & WRAP", Duration.ofSeconds(4));
    }

    /** On the day page: tap the MY CALL / MY WRAP value under its label and set it (24 h). */
    public boolean setMyTime(String label, int h, int m) {
        WebElement value = valueUnder(label);
        if (value == null) return false;
        try {
            value.click();
        } catch (WebDriverException e) {
            return false;
        }
        pause(800);
        return setPickerTime(h, m);
    }

    /**
     * The value cell ("HH:mm" or "—") under a day-page cell label (labels are upper-cased:
     * "UNIT CALL", "MY WRAP", "MEAL 1 START" …): the nearest such text below it, in its column.
     */
    private WebElement valueUnder(String label) {
        if (!scrollToText(label)) return null;
        Rectangle l = rectOf(text(label));
        if (l == null) return null;
        WebElement value = null;
        try {
            for (WebElement e : driver.findElements(textMatches("(\\d{2}:\\d{2}|—)"))) {
                Rectangle r = e.getRect();
                if (r.getY() > l.getY() && r.getY() < l.getY() + 260 && Math.abs(r.getX() - l.getX()) < 160) {
                    if (value == null || r.getY() < value.getRect().getY()) value = e;
                }
            }
        } catch (WebDriverException e) {
            return null;
        }
        return value;
    }

    /** The value under a day-page cell label ("07:00", "—"), or "" when the label isn't on the page. */
    public String cellValue(String label) {
        WebElement v = valueUnder(label);
        try {
            return v == null ? "" : String.valueOf(v.getText()).trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    /** Taps a day-page cell's value: true when a time picker opened (then cancelled, nothing changed). */
    public boolean cellOpensPicker(String label) {
        WebElement v = valueUnder(label);
        if (v == null) return false;
        try {
            v.click();
        } catch (WebDriverException e) {
            return false;
        }
        boolean picker = present(AppiumBy.id("android:id/button1"), Duration.ofSeconds(3));
        if (picker) {
            if (!tap(AppiumBy.id("android:id/button2"), Duration.ofSeconds(2))) back();
        }
        return picker;
    }

    /** Polls a day-page cell until it reads {@code expected} (the report fill lands after the load). */
    public boolean waitCellValue(String label, String expected, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (expected.equals(cellValue(label))) return true;
            pause(800);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** Day page → week list (Back; no prompt on this step). */
    public void backToWeek() {
        toolbarBack();
        pause(800);
    }

    /** Save → wait for the Save button to go (no unsaved edits left). */
    public boolean save() {
        if (!tapText("Save")) return false;
        long deadline = System.currentTimeMillis() + 30000;
        while (System.currentTimeMillis() < deadline) {
            if (hasText("Error", Duration.ZERO) && hasText("OK", Duration.ZERO)) return false;
            if (!hasText("Save", Duration.ZERO) && !hasText("Saving…", Duration.ZERO)) return true;
            pause(700);
        }
        return false;
    }

    /** The server Error dialog's message, or "" (and closes it). */
    public String errorDialog() {
        if (!hasText("Error", Duration.ofSeconds(2))) return "";
        String msg = "";
        try {
            List<WebElement> m = driver.findElements(AppiumBy.id("android:id/message"));
            if (!m.isEmpty()) msg = String.valueOf(m.get(0).getText());
        } catch (WebDriverException ignored) {
        }
        tapDialogButton("OK");
        return msg;
    }

    /** "Submit week" (no confirmation) → waits for the bottom bar to show a non-submit status. */
    public String submitWeek() {
        return submitWeekWithin(Duration.ofSeconds(30));
    }

    /**
     * Like {@link #submitWeek()}, waiting at most {@code wait} for the status to change: a
     * refusal (the app's own check is a toast, unreadable on Android 12+) leaves "Submit week";
     * a server refusal returns "ERROR: {message}".
     */
    public String submitWeekWithin(Duration wait) {
        if (hasUnsavedEdits()) {
            // Opening the week pre-fills empty days from the production report (unsaved);
            // Submit is refused until it is saved ("Save your changes before submitting").
            System.out.println(">>> unsaved report pre-fill on the week — saving it before Submit");
            if (!save()) return "ERROR: couldn't save before submitting: " + errorDialog();
        }
        if (!tapText("Submit week")) return "";
        // A refusal is a toast only (25 Nov r14d, ATC-05: the bar stayed on "Submit week" with no reason read): a screenshot
        // from just after the tap keeps it.
        try {
            pause(700);
            byte[] png = driver.getScreenshotAs(org.openqa.selenium.OutputType.BYTES);
            java.nio.file.Path f = java.nio.file.Paths.get("build", "screenshots", "tc-submit-" + System.currentTimeMillis() + ".png");
            java.nio.file.Files.createDirectories(f.getParent());
            java.nio.file.Files.write(f, png);
            System.out.println(">>> evidence: " + f);
        } catch (Exception ignored) {
        }
        long deadline = System.currentTimeMillis() + wait.toMillis();
        while (System.currentTimeMillis() < deadline) {
            String err = errorDialog();
            if (!err.isEmpty()) return "ERROR: " + err;
            waitNoSpinner(Duration.ofSeconds(10));
            String s = bottomStatus();
            if (!s.isEmpty() && !"Submit week".equals(s)) return s;
            pause(800);
        }
        return bottomStatus();
    }

    // ---- notes ----

    public boolean openAddNote() {
        if (!scrollToText("+ Add note") || !tapText("+ Add note")) return false;
        return hasText("Add a note", Duration.ofSeconds(6));
    }

    /** Taps the sheet's "Add note" button (an empty note must keep the sheet open). */
    public void tapAddNoteButton() {
        tapText("Add note");
        pause(1200);
    }

    public boolean addNoteSheetOpen() {
        return hasText("Add a note", Duration.ofSeconds(2));
    }

    public boolean typeNote(String note) {
        return typeInField("Write your note…", note) || typeInFieldIndex(0, note);
    }

    public boolean noteListed(String note) {
        return hasText(note, Duration.ofSeconds(8)) || scrollToText(note);
    }

    // ---- assignment ----

    /** "+ Assign" → search the completer → pick name (+ designation) → scope → "Save assignment". */
    public boolean assign(String name, String designation, boolean thisWeekOnly) {
        if (!scrollToText("+ Assign") || !tapText("+ Assign")) return false;
        if (!hasText("Save assignment", Duration.ofSeconds(6))) return false;
        typeInField("Search crew", name);
        pause(1200);
        // Rows are name + designation; with duplicate names pick the row whose designation matches.
        WebElement pick = null;
        try {
            for (WebElement n : driver.findElements(text(name))) {
                Rectangle r = n.getRect();
                if (designation == null || designation.isBlank()) { pick = n; break; }
                for (WebElement d : driver.findElements(textContains(designation))) {
                    if (Math.abs(d.getRect().getY() - (r.getY() + r.getHeight())) < 90) { pick = n; break; }
                }
                if (pick != null) break;
            }
            if (pick == null) {
                // 24 Nov r11: the result row reads the name only (no designation under it). One row besides the search box
                // that names them is that person.
                List<WebElement> rows = new java.util.ArrayList<>();
                for (WebElement n : driver.findElements(text(name))) {
                    if (!"android.widget.EditText".equals(n.getAttribute("className")) && !"android.widget.EditText".equals(n.getTagName())) rows.add(n);
                }
                if (rows.size() == 1) pick = rows.get(0);
            }
            if (pick == null) return false;
            pick.click();
        } catch (WebDriverException e) {
            return false;
        }
        pause(600);
        tapText(thisWeekOnly ? "This week" : "All weeks");
        if (!tapText("Save assignment")) return false;
        pause(2500);
        waitNoSpinner(Duration.ofSeconds(20));
        return !hasText("Save assignment", Duration.ofSeconds(1));
    }

    /** The completer card lists the assignee (name + Unassign). */
    public boolean assigneeListed(String name) {
        return scrollToText(name) && hasText("Unassign", Duration.ofSeconds(3));
    }

    /** Unassign → the confirm (titled "Remove allowance") → Remove. */
    public boolean unassign() {
        if (!scrollToText("Unassign") || !tapText("Unassign")) return false;
        // The confirm's button reads "REMOVE" (24 Nov r13, ATC-67: an exact "Remove" wait missed it, as with "SUBMIT").
        if (!hasTextMatching("(?i)remove", Duration.ofSeconds(5)) && !present(AppiumBy.id("android:id/button1"), Duration.ofSeconds(2))) return false;
        if (!tapDialogButton("Remove")) {
            List<WebElement> b1 = driver.findElements(AppiumBy.id("android:id/button1"));
            if (b1.isEmpty()) return false;
            b1.get(0).click();
        }
        pause(2500);
        return true;
    }

    // ================================================================ approval queue (approver)

    public boolean openApprovalQueue() {
        if (!tapText("Approval Queue")) return false;
        if (!waitToolbarTitle("Approval Queue", Duration.ofSeconds(15))) return false;
        waitNoSpinner(Duration.ofSeconds(30));
        return hasAnyText(Duration.ofSeconds(15), "PENDING APPROVAL", "No timecards awaiting approval.");
    }

    /** True when the queue lists {@code owner}'s week ending as in {@code shortRange}. */
    public boolean queueLists(String owner, String shortRange) {
        if (!scrollToText(owner)) return false;
        return hasTextContaining(shortRange, Duration.ofSeconds(3));
    }

    /** Opens {@code owner}'s card for the week (tap the name; the checkbox is separate). */
    public boolean openQueueCard(String owner, String shortRange) {
        if (!queueLists(owner, shortRange)) return false;
        Rectangle range = rectOf(textContains(shortRange));
        try {
            for (WebElement n : driver.findElements(text(owner))) {
                if (range == null || Math.abs(n.getRect().getY() - range.getY()) < 200) {
                    n.click();
                    break;
                }
            }
        } catch (WebDriverException e) {
            return false;
        }
        waitNoSpinner(Duration.ofSeconds(30));
        return hasText("TOTAL TO APPROVE", Duration.ofSeconds(15)) || hasText("DAILY BREAKDOWN", Duration.ofSeconds(3));
    }

    /** Detail: Reject → reason box → "Send rejection" (reason may be empty: the app sends it anyway). */
    public boolean reject(String reason) {
        if (!hasText("REASON FOR REJECTION", Duration.ofSeconds(1)) && !scrollToText("REASON FOR REJECTION")) {
            // "Reject" toggles the reason box: only tap it while the box is closed (it may be open below the visible part).
            if (!scrollToText("Reject") || !tapText("Reject")) return false;
            // The box is built into the page below the visible part (24 Nov r12, ATC-06: the bottom bar overlays the day list,
            // so it wasn't on screen to be found): scroll to it.
            if (!hasText("REASON FOR REJECTION", Duration.ofSeconds(3)) && !scrollToText("REASON FOR REJECTION")) return false;
        }
        if (!reason.isEmpty()) typeInField("What needs to change?", reason);
        scrollToText("Send rejection");
        return tapText("Send rejection");
    }

    /** Detail: "Approve £…" (no confirmation). */
    public boolean approve() {
        By btn = AppiumBy.androidUIAutomator("new UiSelector().textStartsWith(\"Approve \")");
        try {
            driver.findElement(AppiumBy.androidUIAutomator(
                    "new UiScrollable(new UiSelector().scrollable(true)).scrollIntoView(new UiSelector().textStartsWith(\"Approve £\"))"));
        } catch (WebDriverException ignored) {
        }
        return tap(btn, Duration.ofSeconds(5));
    }

    public boolean onQueueList() {
        return hasAnyText(Duration.ofSeconds(10), "PENDING APPROVAL", "No timecards awaiting approval.")
                && !hasText("TOTAL TO APPROVE", Duration.ZERO);
    }

    // ================================================================ review inbox (owner)

    public boolean openReviewInbox() {
        scrollToTop();
        if (!tapText("Review Inbox")) return false;
        if (!waitToolbarTitle("Review Inbox", Duration.ofSeconds(15))) return false;
        waitNoSpinner(Duration.ofSeconds(30));
        return true;
    }

    /** Opens the inbox week card "By {completer}" for the range. */
    public boolean openInboxWeek(String completer, String shortRange) {
        if (!scrollToText("By " + completer)) return false;
        if (!tapTextContaining(shortRange) && !tapText("By " + completer)) return false;
        waitNoSpinner(Duration.ofSeconds(20));
        return hasTextContaining("awaiting", Duration.ofSeconds(10)) || hasText("Monday", Duration.ofSeconds(3));
    }

    /** Toggles a day card open by its full weekday ("Monday"). */
    public boolean openInboxDay(String weekday) {
        return scrollToText(weekday) && tapText(weekday);
    }

    /** Return → "Return to completer"; empty note must be refused (stays in return mode). */
    public boolean returnDay(String note) {
        if (!scrollToText("Return") || !tapText("Return")) return false;
        if (!hasText("REASON FOR RETURN", Duration.ofSeconds(5))) return false;
        if (!note.isEmpty()) typeInField("What needs to change?", note);
        scrollToText("Return to completer");
        return tapText("Return to completer");
    }

    public boolean returnBoxOpen() {
        return hasText("REASON FOR RETURN", Duration.ofSeconds(2));
    }

    public boolean approveDay() {
        return scrollToText("Approve day") && tapText("Approve day");
    }

    // ================================================================ assigned / completer

    public boolean openAssigned() {
        if (!tapText("Assigned Time Card")) return false;
        if (!waitToolbarTitle("Assigned Time Cards", Duration.ofSeconds(15))) return false;
        waitNoSpinner(Duration.ofSeconds(30));
        return true;
    }

    /**
     * The Assigned Time Cards row "owner / range": the range text whose owner line sits just above it (as {@link #assignedRows()}
     * pairs them), looked for from the top of the "All" list down, a swipe at a time, until the list stops moving. Null when
     * it isn't listed. 25 Nov (Review ATC-63, not re-run): the old lookup scrolled to the FIRST row of the owner and checked the
     * range was on screen, so a week deep in a 42-row "All weeks" list (8 Jun – 14 Jun 2026) was never found.
     */
    private WebElement assignedRow(String owner, String range) {
        tapText("All");
        // 25 Nov 17:52 (Review ATC-63): one pass found 25 May – 31 May 2026, the next pass on the same list scrolled to the
        // bottom without it. The quick swipe can fling past rows over Wi-Fi adb, so the scan drags slowly (no fling, a third
        // of the screen, rows overlap from one screen to the next) and takes a second pass before giving up.
        List<String> seen = new ArrayList<>();
        for (int pass = 0; pass < 2; pass++) {
            assignedListTop();
            seen.clear();
            String last = null;
            for (int i = 0; i < 60; i++) {
                try {
                    for (WebElement rg : driver.findElements(text(range))) {
                        Rectangle r = rg.getRect();
                        for (WebElement t : driver.findElements(text(owner))) {
                            Rectangle q = t.getRect();
                            int dy = r.getY() - q.getY();
                            if (dy > 0 && dy < 140 && Math.abs(q.getX() - r.getX()) < 40) return rg;
                        }
                    }
                    StringBuilder now = new StringBuilder();
                    for (WebElement e : driver.findElements(textMatches(RANGE_RX))) {
                        String t = e.getText();
                        now.append(t).append('|');
                        if (!seen.contains(t)) seen.add(t);
                    }
                    if (now.toString().equals(last)) break;   // the list no longer moves: the end
                    last = now.toString();
                } catch (WebDriverException ignored) {
                }
                dragUp();
            }
        }
        System.out.println(">>> Assigned Time Cards: no " + owner + " · " + range + " in two passes; ranges read: " + seen);
        return null;
    }

    /** Back to the first row of the Assigned list: drags down until the first range on screen stops changing. */
    private void assignedListTop() {
        String last = null;
        for (int i = 0; i < 40; i++) {
            swipeDown();
            String first = firstTextMatching(RANGE_RX);
            if (first != null && first.equals(last)) return;
            last = first;
        }
    }

    /** A slow drag up by a third of the screen that stops before lifting, so the list doesn't fling past rows. */
    private void dragUp() {
        org.openqa.selenium.Dimension s = driver.manage().window().getSize();
        int x = s.getWidth() / 2, y1 = (int) (s.getHeight() * 0.70), y2 = (int) (s.getHeight() * 0.37);
        org.openqa.selenium.interactions.PointerInput finger =
                new org.openqa.selenium.interactions.PointerInput(org.openqa.selenium.interactions.PointerInput.Kind.TOUCH, "finger");
        org.openqa.selenium.interactions.Sequence seq = new org.openqa.selenium.interactions.Sequence(finger, 1);
        seq.addAction(finger.createPointerMove(Duration.ZERO, org.openqa.selenium.interactions.PointerInput.Origin.viewport(), x, y1));
        seq.addAction(finger.createPointerDown(0));
        seq.addAction(finger.createPointerMove(Duration.ofMillis(1500), org.openqa.selenium.interactions.PointerInput.Origin.viewport(), x, y2));
        seq.addAction(new org.openqa.selenium.interactions.Pause(finger, Duration.ofMillis(400)));
        seq.addAction(finger.createPointerUp(0));
        try {
            driver.perform(java.util.Collections.singletonList(seq));
        } catch (WebDriverException ignored) {
        }
        pause(400);
    }

    public boolean assignedLists(String owner, String range) {
        return assignedRow(owner, range) != null;
    }

    public boolean openAssignedWeek(String owner, String range) {
        WebElement row = assignedRow(owner, range);
        if (row == null) return false;
        try {
            row.click();
        } catch (WebDriverException e) {
            return false;
        }
        return waitToolbarTitle("Assigned · " + owner, Duration.ofSeconds(15)) && waitNoSpinner(Duration.ofSeconds(30));
    }

    /** Completer day header "MON · 17 Nov" → expand. */
    public boolean openCompleterDay(String dow, String date) {
        String h = dow + " · " + date;
        if (!scrollToText(h)) return false;
        if (hasText("TIME IN", Duration.ZERO) && textsBetween(text(h), null).contains("TIME IN")) return true;
        return tapText(h) && hasText("TIME IN", Duration.ofSeconds(5));
    }

    /** Completer: day-type chip → "Day type" sheet → row. */
    public boolean setCompleterDayType(String dow, String date, String code, String label) {
        String h = dow + " · " + date;
        scrollToText(h);
        Rectangle hr = rectOf(text(h));
        if (hr == null) return false;
        // the type chip sits on the header row, right of the date
        try {
            for (WebElement e : driver.findElements(textMatches("(—|SWD|CWD|SCWD|Prep|Wrap|Post|Flat|Custom|Turnaround|Travel|Day-Off|Half Day|Idle Day|.*Holiday.*|Sick.*)"))) {
                Rectangle r = e.getRect();
                if (Math.abs(r.getY() - hr.getY()) < 60 && r.getX() > hr.getX()) {
                    e.click();
                    break;
                }
            }
        } catch (WebDriverException e) {
            return false;
        }
        if (!hasText("Day type", Duration.ofSeconds(5))) return false;
        String rx = "(" + java.util.regex.Pattern.quote(label) + "|.*  ·  " + code + ")";
        if (!scrollToTextMatching(rx) || !tapTextMatching(rx)) {
            tapText("✕");
            return false;
        }
        pause(1000);
        return true;
    }

    /** Completer: TIME IN / TIME OUT cell ("Set" or a time) → picker. */
    public boolean setCompleterTime(String label, int h, int m) {
        if (!scrollToText(label)) return false;
        Rectangle l = rectOf(text(label));
        if (l == null) return false;
        try {
            for (WebElement e : driver.findElements(textMatches("(Set|\\d{2}:\\d{2})"))) {
                Rectangle r = e.getRect();
                if (r.getY() > l.getY() && r.getY() < l.getY() + 220 && Math.abs(r.getX() - l.getX()) < 160) {
                    e.click();
                    pause(800);
                    return setPickerTime(h, m);
                }
            }
        } catch (WebDriverException ignored) {
        }
        return false;
    }

    /** The completer editor auto-saves every 4 s while dirty: give it one cycle (+ the save itself). */
    public void waitAutoSave() {
        pause(5000);
        waitTextGone("Saving…", Duration.ofSeconds(15));
    }

    /** Footer "Submit to {first} for review" → confirm dialog "Submit". */
    public boolean submitForReview(String ownerFirstName) {
        String label = "Submit to " + ownerFirstName + " for review";
        if (!scrollToText(label) || !tapText(label)) return false;
        // The confirm's button reads "SUBMIT" (24 Nov r13, ATC-64: an exact "Submit" wait missed it and the dialog stayed).
        if (!hasTextMatching("(?i)submit", Duration.ofSeconds(5))) return false;
        if (!tapDialogButton("Submit")) return false;
        pause(2500);
        return true;
    }

    /** Any pay amount on screen ("£…") — the completer must never see rates. */
    public boolean anyMoneyShown() {
        return screenTextsScrolled(8).stream().anyMatch(t -> t.matches(".*[£$€]\\s?\\d.*"));
    }

    /**
     * The HH:mm values on one completer day's card, top to bottom: the folded header row reads "08:00 → 18:00", the open card
     * holds them under TIME IN / TIME OUT. Read from the day's header down to the next day's header (or the screen's end when
     * that header is off screen), so another open day's empty cells aren't taken for this day's.
     */
    public List<String> completerDayTimes(String dow, String date, String nextDow, String nextDate) {
        String h = dow + " · " + date;
        if (!scrollToText(h)) return new ArrayList<>();
        List<String> out = new ArrayList<>();
        for (String t : textsBetween(text(h), nextDow == null ? null : text(nextDow + " · " + nextDate))) {
            if (t.matches("\\d{2}:\\d{2}")) out.add(t);
        }
        return out;
    }

    /** The completer cell under TIME IN / TIME OUT ("Set", "—" or "HH:mm"), or "". */
    public String completerCell(String label) {
        if (!scrollToText(label)) return "";
        Rectangle l = rectOf(text(label));
        if (l == null) return "";
        try {
            for (WebElement e : driver.findElements(textMatches("(Set|—|\\d{2}:\\d{2})"))) {
                Rectangle r = e.getRect();
                if (r.getY() > l.getY() && r.getY() < l.getY() + 220 && Math.abs(r.getX() - l.getX()) < 160) {
                    return String.valueOf(e.getText()).trim();
                }
            }
        } catch (WebDriverException ignored) {
        }
        return "";
    }

    public boolean unsavedPromptShown() {
        return hasText("Unsaved changes", Duration.ofSeconds(2));
    }

    // ================================================================ money, day types (22 Nov)

    /** A money text as the Time Card screens print it: symbol + "%,.2f" (Locale.UK), "~" on estimates. */
    public static final String MONEY_RX = "~?[£$€]\\s?[\\d,]+\\.\\d{2}";

    /** "£1,234.50" → 1234.5; NaN when there is no number. */
    public static double amount(String money) {
        String d = money == null ? "" : money.replaceAll("[^0-9.]", "");
        if (d.isEmpty()) return Double.NaN;
        try {
            return Double.parseDouble(d);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /**
     * Day types that are NOT worked days for the capped bases (the app's port of the web
     * helper, TimecardAllowanceCalc.NOT_WORKED: REST, Holiday, Sick, Sick (Unpaid), Idle Day,
     * Sick (Paid), Sick (SSP), Non-work Holiday Pay), by their on-screen labels; an unset day
     * ("—") isn't worked either.
     */
    public static final java.util.Set<String> NOT_WORKED = java.util.Set.of(
            "", "—", "Day-Off", "REST", "Holiday", "Sick", "Sick (Unpaid)", "Idle Day", "Sick (Paid)", "Sick (SSP)",
            "Non-work Holiday Pay");

    /** The seven day types on the week list (label without " ▾"; "" when a card has no editable pill). */
    public List<String> allDayTypes() {
        List<String> out = new ArrayList<>();
        for (String d : DOW) out.add(dayType(d));
        scrollToTop();
        return out;
    }

    public static int workedDays(List<String> types) {
        int n = 0;
        for (String t : types) if (!NOT_WORKED.contains(t.trim())) n++;
        return n;
    }

    /** Scrolls the text clear of the fixed bottom bar (Save / Submit overlay the lowest part of the scroll). */
    private Rectangle clearOfBar(By by) {
        Rectangle r = rectOf(by);
        int h = driver.manage().window().getSize().getHeight();
        if (r != null && r.getY() > h * 0.68) {
            int w = driver.manage().window().getSize().getWidth();
            swipe(w / 2, (int) (h * 0.62), w / 2, (int) (h * 0.38));
            r = rectOf(by);
        }
        return r;
    }

    /** The first element matching {@code by} on the same row as {@code row} (centres within 55 px), right of it. */
    private WebElement onRowOf(Rectangle row, By by) {
        if (row == null) return null;
        int mid = row.getY() + row.getHeight() / 2;
        try {
            for (WebElement e : driver.findElements(by)) {
                Rectangle r = e.getRect();
                if (Math.abs(r.getY() + r.getHeight() / 2 - mid) < 55 && r.getX() > row.getX()) return e;
            }
        } catch (WebDriverException ignored) {
        }
        return null;
    }

    /** Taps the "+ Add" on the row of a header text (day-page sections, the week's allowances card). */
    public boolean tapAddOnRow(String header) {
        if (!scrollToText(header)) return false;
        WebElement add = onRowOf(clearOfBar(text(header)), text("+ Add"));
        if (add == null) return false;
        try {
            add.click();
        } catch (WebDriverException e) {
            return false;
        }
        pause(900);
        return true;
    }

    /** True when the header's row offers "+ Add". */
    public boolean addOfferedOnRow(String header) {
        if (!scrollToText(header)) return false;
        return onRowOf(rectOf(text(header)), text("+ Add")) != null;
    }

    /** Day page: the money total on a section's header row (ALLOWANCES / RENTALS / UPGRADES &amp; EXTRAS), or "". */
    public String sectionTotal(String section) {
        if (!scrollToText(section)) return "";
        WebElement m = onRowOf(rectOf(text(section)), textMatches(MONEY_RX));
        try {
            return m == null ? "" : String.valueOf(m.getText()).trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    // ---- allowances / rentals / extras ----

    public static final String WEEK_ENTRIES = "ALLOWANCES, RENTALS & EXTRAS";
    public static final List<String> BASES = List.of("Daily", "5 Days Week", "3 in 5", "Per Mile");

    /** Week list: the allowances card's "+ Add" → the "Add" list → Allowance / Rental / Upgrades &amp; Extras. */
    public boolean openWeekAdd(String category) {
        if (!tapAddOnRow(WEEK_ENTRIES)) return false;
        if (!hasText(category, Duration.ofSeconds(6))) return false;
        return tapText(category);
    }

    /**
     * Week list: "+ Add" → {@code category} → the sheet's basis field → the "Basis" list: its options. Both
     * the list and the sheet are closed again (nothing is added). Empty when a step can't be done.
     */
    public List<String> weekBasisOptions(String category, String sheetTitle) {
        List<String> out = new ArrayList<>();
        if (!openWeekAdd(category) || !hasText(sheetTitle, Duration.ofSeconds(6))) return out;
        WebElement field = null;
        try {
            for (WebElement e : driver.findElements(textMatches("(Daily|5 Days Week|3 in 5|Per Mile)"))) {
                if (field == null || e.getRect().getY() > field.getRect().getY()) field = e;
            }
            if (field != null) {
                field.click();
                if (hasText("Basis", Duration.ofSeconds(5))) {
                    for (WebElement row : driver.findElements(AppiumBy.id("android:id/text1"))) {
                        String t = String.valueOf(row.getText()).trim();
                        if (!t.isEmpty()) out.add(t);
                    }
                    if (out.isEmpty()) for (String b : BASES) if (hasText(b, Duration.ZERO)) out.add(b);
                    back();
                }
            }
        } catch (WebDriverException ignored) {
        }
        if (hasText(sheetTitle, Duration.ofSeconds(1))) back();
        return out;
    }

    /** Day page: a section's "+ Add" (straight to that kind's sheet). */
    public boolean openDayAdd(String section) {
        return tapAddOnRow(section);
    }

    /**
     * The open Add sheet ("Add allowance" / "Add rental" / "Add upgrade / extra"): OR ADD YOUR
     * OWN → Name, Rate, Basis (picked from the "Basis" list when it differs) → the sheet's Save.
     * Adds are buffered (the week's Save persists them). Returns false with the sheet left open
     * when a step can't be done.
     */
    public boolean addCustomEntry(String sheetTitle, String name, String rate, String basis) {
        if (!hasText(sheetTitle, Duration.ofSeconds(6))) return false;
        if (!typeInField("Name — e.g. Standby fee", name)) return false;
        if (!typeInField("Rate — 0.00", rate)) return false;
        WebElement field = null;
        try {
            for (WebElement e : driver.findElements(textMatches("(Daily|5 Days Week|3 in 5|Per Mile)"))) {
                if (field == null || e.getRect().getY() > field.getRect().getY()) field = e;
            }
        } catch (WebDriverException ignored) {
        }
        if (field == null) return false;
        Rectangle basisRect = field.getRect();
        try {
            if (basis != null && !basis.equals(String.valueOf(field.getText()).trim())) {
                field.click();
                if (!hasText("Basis", Duration.ofSeconds(5))) return false;
                if (!tapText(basis)) return false;
                pause(600);
                if (!hasText(basis, Duration.ofSeconds(2))) return false;
            }
        } catch (WebDriverException e) {
            return false;
        }
        // The sheet's Save sits right under the basis field (the week's bottom-bar Save is further down).
        WebElement save = null;
        try {
            for (WebElement e : driver.findElements(text("Save"))) {
                int y = e.getRect().getY();
                if (y > basisRect.getY() && (save == null || y < save.getRect().getY())) save = e;
            }
            if (save == null) return false;
            save.click();
        } catch (WebDriverException e) {
            return false;
        }
        pause(1200);
        return !hasText(sheetTitle, Duration.ofSeconds(2));
    }

    /** Week list: the amount on the allowances card's row for {@code label} (e.g. "£20.00"), or "" when no row. */
    public String weekRowAmount(String label) {
        if (!scrollToText(WEEK_ENTRIES)) return "";
        if (!scrollToText(label)) return "";
        Rectangle l = rectOf(text(label));
        if (l == null) return "";
        int mid = l.getY() + l.getHeight();   // the amount sits level with the label + its days line
        try {
            for (WebElement e : driver.findElements(textMatches(MONEY_RX))) {
                Rectangle r = e.getRect();
                if (Math.abs(r.getY() + r.getHeight() / 2 - mid) < 70 && r.getX() > l.getX()) return String.valueOf(e.getText()).trim();
            }
        } catch (WebDriverException ignored) {
        }
        return "";
    }

    /** Week list: the allowances card's texts (header to "Week total" and its amount), for messages. */
    public List<String> weekEntriesTexts() {
        if (!scrollToText(WEEK_ENTRIES)) return List.of();
        scrollToText("Week total");
        By header = text(WEEK_ENTRIES);
        if (rectOf(header) == null) return textsBetween(text("ALLOWANCES"), null);
        return textsBetween(header, textMatches("Totals are estimates.*"));
    }

    // ---- meals ----

    /** Day page: the Meal 1 cell → "Add meal break" (defaults MEAL START 13:00, MEAL END 13:30) → "Add meal". */
    public boolean addDefaultMeal() {
        WebElement cell = valueUnder("MEAL 1 START");
        if (cell == null) return false;
        try {
            cell.click();
        } catch (WebDriverException e) {
            return false;
        }
        if (!hasText("Add meal break", Duration.ofSeconds(6))) return false;
        if (!hasText("13:00", Duration.ofSeconds(2)) || !hasText("13:30", Duration.ofSeconds(1))) return false;
        if (!tapText("Add meal")) return false;
        pause(1000);
        return !hasText("Add meal break", Duration.ofSeconds(1));
    }

    // ---- production report ----

    /** Day page: "Production report" → the "Import from …" sheet; returns its title ("" when it didn't open). */
    public String openProductionReportImport() {
        if (!scrollToText("Production report")) return "";
        clearOfBar(text("Production report"));
        if (!tapText("Production report")) return "";
        if (!hasTextMatching("Import from .*", Duration.ofSeconds(12))) return "";
        return firstTextMatching("Import from .*");
    }

    public boolean useTheseTimes() {
        if (!tapText("Use these times")) return false;
        pause(1000);
        return true;
    }

    // ---- read-only (locked) week ----

    /** "This timecard is {status} and locked — it can no longer be edited." → the status, or "". */
    public String lockedBannerStatus() {
        scrollToTop();
        String t = firstTextMatching("This timecard is .* and locked — it can no longer be edited\\.");
        return t.isEmpty() ? "" : t.replaceFirst("^This timecard is (.*) and locked — .*$", "$1");
    }

    /** Day cards whose type pill still offers the day-type sheet (" ▾"), by DOW. */
    public List<String> editableDays() {
        List<String> out = new ArrayList<>();
        for (String d : DOW) if (dayTypePill(d) != null) out.add(d);
        scrollToTop();
        return out;
    }

    // ---- history ----

    /**
     * Weekly → History → All → the week's card, expanded: its texts from the range down to
     * the "View Full Time Card" row (status pill, CORE PAY …, and whatever actions it offers).
     * Leaves History open on that card. Empty when History doesn't list the week.
     */
    public List<String> historyWeekCard(long startMs) {
        String range = weekRange(startMs);
        scrollToTop();
        if (!tapText("History")) return List.of();
        if (!waitToolbarTitle("History", Duration.ofSeconds(15))) return List.of();
        waitNoSpinner(Duration.ofSeconds(30));
        tapText("All");
        // A past week's card starts collapsed (only the current week opens by itself): one tap opens it.
        if (!scrollToText(range) || !tapText(range)) return List.of();
        pause(1200);
        scrollToText("View Full Time Card");
        Rectangle top = rectOf(text(range));
        List<String> out = new ArrayList<>();
        try {
            WebElement view = null;
            for (WebElement b : driver.findElements(text("View Full Time Card"))) {
                if (top == null || b.getRect().getY() > top.getY()) { view = b; break; }
            }
            int y0 = top == null ? 0 : top.getY() - 10;
            int y1 = view == null ? Integer.MAX_VALUE : view.getRect().getY() + 260;
            for (WebElement e : driver.findElements(textMatches("(?s).*\\S.*"))) {
                int y = e.getRect().getY();
                if (y >= y0 && y <= y1) out.add(String.valueOf(e.getText()).trim());
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    /** History's open card → "View Full Time Card" (the one under the week's range) → that week on Weekly. */
    public boolean viewFullFromHistory(long startMs) {
        String range = weekRange(startMs);
        Rectangle top = rectOf(text(range));
        try {
            for (WebElement b : driver.findElements(text("View Full Time Card"))) {
                if (top == null || b.getRect().getY() > top.getY()) {
                    b.click();
                    break;
                }
            }
        } catch (WebDriverException e) {
            return false;
        }
        return waitToolbarTitle("Weekly Time Card", Duration.ofSeconds(15)) && waitWeekLoaded(Duration.ofSeconds(45));
    }

    // ---- review inbox: whole week ----

    /** Detail: "Return All to Completer" → REASON FOR RETURN (ALL DAYS) → the note → "Return All to Completer". */
    public boolean returnAll(String note) {
        if (!hasText("REASON FOR RETURN (ALL DAYS)", Duration.ofSeconds(1))) {
            if (!scrollToText("Return All to Completer") || !tapText("Return All to Completer")) return false;
            if (!hasText("REASON FOR RETURN (ALL DAYS)", Duration.ofSeconds(5))) return false;
        }
        if (!note.isEmpty() && !typeInField("What needs to change?", note)) return false;
        scrollToText("Return All to Completer");
        WebElement go = null;
        try {
            for (WebElement e : driver.findElements(text("Return All to Completer"))) {
                if (go == null || e.getRect().getY() > go.getRect().getY()) go = e;
            }
            if (go == null) return false;
            go.click();
        } catch (WebDriverException e) {
            return false;
        }
        pause(2500);
        waitNoSpinner(Duration.ofSeconds(20));
        return true;
    }

    public boolean returnAllBoxOpen() {
        return hasText("REASON FOR RETURN (ALL DAYS)", Duration.ofSeconds(2));
    }

    /** Detail: "Approve All Days" (immediate on Android — no confirm). */
    public boolean approveAllDays() {
        if (!scrollToText("Approve All Days") || !tapText("Approve All Days")) return false;
        pause(2500);
        waitNoSpinner(Duration.ofSeconds(20));
        return true;
    }

    public static final List<String> WEEKDAYS = List.of("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday");

    /** Review detail: each listed day's status pill (Approved / Returned / Under Review / Pending), by weekday. */
    public java.util.Map<String, String> inboxDayStatuses() {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        scrollToTop();
        int stable = 0;
        for (int i = 0; i < 8 && stable < 2; i++) {
            int before = out.size();
            for (String day : WEEKDAYS) {
                if (out.containsKey(day)) continue;
                Rectangle r = rectOf(text(day));
                WebElement pill = onRowOf(r, textMatches("(Approved|Returned|Under Review|Pending)"));
                if (pill != null) {
                    try {
                        out.put(day, String.valueOf(pill.getText()).trim());
                    } catch (WebDriverException ignored) {
                    }
                }
            }
            stable = out.size() == before ? stable + 1 : 0;
            swipeUp();
        }
        scrollToTop();
        return out;
    }

    // ---- assigned time cards: order ----

    /** One Assigned Time Cards row: the owner and the week range, in list order. */
    public record AssignedRow(String owner, String range) {
    }

    /** Every row of Assigned Time Cards (All), top to bottom: owner name + "d MMM – d MMM yyyy". */
    public List<AssignedRow> assignedRows() {
        List<AssignedRow> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        tapText("All");
        scrollToTop();
        int stable = 0;
        for (int i = 0; i < 25 && stable < 2; i++) {
            int before = out.size();
            try {
                List<WebElement> ranges = new ArrayList<>(driver.findElements(textMatches(RANGE_RX)));
                ranges.sort(java.util.Comparator.comparingInt(e -> e.getRect().getY()));
                for (WebElement rg : ranges) {
                    Rectangle r = rg.getRect();
                    String owner = "";
                    int bestDy = Integer.MAX_VALUE;
                    for (WebElement t : driver.findElements(textMatches("(?s).*\\S.*"))) {
                        Rectangle q = t.getRect();
                        int dy = r.getY() - q.getY();
                        if (dy > 0 && dy < 140 && Math.abs(q.getX() - r.getX()) < 40 && dy < bestDy) {
                            bestDy = dy;
                            owner = String.valueOf(t.getText()).trim();
                        }
                    }
                    String range = String.valueOf(rg.getText()).trim();
                    if (!owner.isEmpty() && seen.add(owner + "|" + range)) out.add(new AssignedRow(owner, range));
                }
            } catch (WebDriverException ignored) {
            }
            stable = out.size() == before ? stable + 1 : 0;
            swipeUp();
        }
        scrollToTop();
        return out;
    }

    /** The start date of a "d MMM – d MMM yyyy" range (the start's year is the end's, or one less across New Year). */
    public static java.time.LocalDate rangeStart(String range) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{1,2}) (\\w{3})\\w* – (\\d{1,2}) (\\w{3})\\w* (\\d{4})").matcher(range);
        if (!m.find()) return null;
        java.util.List<String> months = List.of("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec");
        int sm = months.indexOf(m.group(2).toLowerCase(Locale.ROOT)) + 1;
        int em = months.indexOf(m.group(4).toLowerCase(Locale.ROOT)) + 1;
        if (sm == 0 || em == 0) return null;
        int year = Integer.parseInt(m.group(5));
        return java.time.LocalDate.of(sm > em ? year - 1 : year, sm, Integer.parseInt(m.group(1)));
    }
}
