package com.zillit.automation.pages;

import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.By;
import org.openqa.selenium.Rectangle;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Tools → PAYROLL (Account Hub). On Android it is READ-ONLY for every role, like
 * iOS (code survey of origin/development, 21 Nov 2026):
 *
 * <ul>
 *   <li>Landing "Payroll" (TimecardPayrollLandingActivity): header "PAYROLL
 *       MANAGEMENT" and ONE tile, "Producer Board Payroll Status". Without access
 *       (no Payroll right, not Accounts department, not a producer): "You don't
 *       have access to the payroll module."</li>
 *   <li>Producer Board (TimecardProducerBoardActivity): a LIST (week stepper
 *       "WEEK n" + "d MMM – d MMM yyyy", icon-only chevrons, "Go to this week",
 *       "Search crew…", crew grouped by department with a status pill) and a
 *       DETAIL (KPIs, DAILY BREAKDOWN day cards, WEEKLY ALLOWANCES &amp; RENTALS).</li>
 *   <li>Processing / Run / Accountant Payroll / BACS are built but unreachable
 *       (the landing filters their tiles; the activities are not exported).</li>
 * </ul>
 *
 * The screens are programmatic Views with no resource ids (only the shared
 * toolbar has ids), and every reload rebuilds every view — re-find after each step.
 */
public class PayrollPage extends TextScreenPage {

    public static final String[] TOOL_NAMES = {"Payroll"};
    public static final String LANDING_TITLE = "Payroll";
    public static final String BOARD_TILE = "Producer Board Payroll Status";
    public static final String NO_ACCESS = "You don't have access to the payroll module.";
    public static final String BOARD_TITLE = "Producer Board";
    public static final String BOARD_INTRO =
            "Read-only view of crew payroll status. Tap a crew member to see their week breakdown.";
    public static final String GO_TO_THIS_WEEK = "Go to this week";
    public static final String SEARCH_HINT = "Search crew…";
    public static final String EMPTY_WEEK = "No timecards exist for this week yet.";
    public static final String WEEK_RX = "WEEK \\d{1,2}";
    /** "23 Nov – 29 Nov 2026"; months can be 4 letters ("28 Sept – 4 Oct 2026" on the phone, 23 Nov run). */
    public static final String RANGE_RX = "\\d{1,2} \\p{L}{3,5}\\.? – \\d{1,2} \\p{L}{3,5}\\.? \\d{4}";

    /** The web workspace's tiles: none of them may show on Android (read-only). */
    public static final List<String> WORKSPACE_TILES = List.of(
            "Payroll Processing", "Payroll Run", "Payroll History", "Payroll Entry Setup",
            "Production Report Payroll", "Accountant Payroll", "BACS & Payslips");

    /** Labels of write actions that exist only on the unreachable screens. */
    public static final List<String> WRITE_ACTIONS = List.of(
            "Mark paid", "Mark unpaid", "Final approve", "Lock", "Add claim", "Export CSV",
            "Submit BACS file", "Dispatch payslips", "Approve", "Reject");

    /** Status pill labels (ProducerBoardMapper) — unmapped statuses show raw, e.g. "Final_approved". */
    public static final Set<String> KNOWN_STATUSES = Set.of(
            "Draft", "Awaiting", "Submitted", "Pending", "Approved", "Paid", "Unpaid", "Rejected",
            "Returned", "Queried", "Final_approved", "Locked", "Posted", "—");

    public static final List<String> KPI_LABELS = List.of("BASIC", "WORKED", "OVERTIME", "ALLOWANCES", "EST. GROSS");

    public PayrollPage(AndroidDriver driver) {
        super(driver);
    }

    // ---------------- landing ----------------

    public boolean isLanding(Duration timeout) {
        return waitToolbarTitle(LANDING_TITLE, timeout)
                && (hasText("PAYROLL MANAGEMENT", Duration.ofSeconds(4)) || hasText(NO_ACCESS, Duration.ofSeconds(2)));
    }

    public boolean noAccessShown() {
        return hasText(NO_ACCESS, Duration.ofSeconds(2));
    }

    public boolean openProducerBoard() {
        if (!tapText(BOARD_TILE)) return false;
        return waitToolbarTitle(BOARD_TITLE, Duration.ofSeconds(15));
    }

    // ---------------- board: list ----------------

    /**
     * Waits for the board's week to load: the stepper's "WEEK n" (the board UI itself, ahtc_pb_week_caps), the
     * spinner gone, then the week's content — crew rows under department headers, or "No timecards exist for this
     * week yet." Only "WEEK n" is required: a week whose content never settles still counts as loaded (the case's
     * own checks say what's missing).
     */
    public boolean waitBoardLoaded(Duration timeout) {
        if (!hasTextMatching(WEEK_RX, timeout)) return false;
        waitNoSpinner(timeout);
        long deadline = System.currentTimeMillis() + Math.min(timeout.toMillis(), 15_000);
        while (System.currentTimeMillis() < deadline) {
            if (hasText(EMPTY_WEEK, Duration.ZERO) || !departmentHeaders().isEmpty()) break;
            pause(500);
        }
        pause(500);
        return true;
    }

    public String weekLabel() { return firstTextMatching(WEEK_RX); }

    public String rangeLabel() { return firstTextMatching(RANGE_RX); }

    /**
     * The stepper's two chevrons (icon-only FrameLayouts with an ImageView, no
     * text, no content-desc) on the row of "WEEK n": index 0 = back, 1 = forward.
     */
    private List<WebElement> chevrons() {
        List<WebElement> out = new ArrayList<>();
        try {
            List<WebElement> week = driver.findElements(textMatches(WEEK_RX));
            if (week.isEmpty()) return out;
            Rectangle w = week.get(0).getRect();
            int midY = w.getY() + w.getHeight() / 2;
            for (WebElement f : driver.findElements(By.xpath("//android.widget.FrameLayout[./android.widget.ImageView]"))) {
                Rectangle r = f.getRect();
                // same card row: the chevron's vertical span covers the week label's middle (±60px)
                if (r.getY() - 60 <= midY && midY <= r.getY() + r.getHeight() + 60 && r.getWidth() < w.getWidth() * 3) {
                    out.add(f);
                }
            }
            out.sort(Comparator.comparingInt(e -> e.getRect().getX()));
        } catch (WebDriverException ignored) {
        }
        if (out.size() > 2) out = List.of(out.get(0), out.get(out.size() - 1));
        return out;
    }

    /** The back chevron; true once the range shows the previous week and it has loaded. */
    public boolean previousWeek() {
        String before = weekLabel() + " · " + rangeLabel();
        List<WebElement> c = chevrons();
        if (c.isEmpty()) return false;
        try {
            c.get(0).click();
        } catch (WebDriverException e) {
            return false;
        }
        return waitRangeChange(before, Duration.ofSeconds(30)) && waitBoardLoaded(Duration.ofSeconds(30));
    }

    /** Waits until the range label reads something other than {@code before} (the week really changed). */
    private boolean waitRangeChange(String before, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            pause(400);
            String now = weekLabel() + " · " + rangeLabel();
            if (!weekLabel().isEmpty() && !now.equals(before)) return true;
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /**
     * Steps back from the shown week, up to {@code maxWeeks}, to the first week with time cards (crew rows, not
     * "No timecards exist for this week yet."). True when the shown week has crew.
     */
    public boolean stepBackToWeekWithCrew(int maxWeeks) {
        for (int i = 0; i <= maxWeeks; i++) {
            if (!emptyWeekShown() && !departmentHeaders().isEmpty()) return true;
            if (i == maxWeeks || !previousWeek()) return false;
        }
        return false;
    }

    /** Taps the forward chevron; returns true if the week label changed. */
    public boolean nextWeekChanges() {
        String before = weekLabel() + rangeLabel();
        List<WebElement> c = chevrons();
        if (c.size() < 2) return false;
        try {
            c.get(1).click();
        } catch (WebDriverException e) {
            return false;
        }
        // A disabled chevron changes nothing: give it time to (not) move, then compare.
        pause(2500);
        waitBoardLoaded(Duration.ofSeconds(20));
        return !before.equals(weekLabel() + rangeLabel());
    }

    /** The forward chevron reports clickable=false on the current period. */
    public boolean nextChevronClickable() {
        List<WebElement> c = chevrons();
        if (c.size() < 2) return false;
        try {
            return Boolean.parseBoolean(c.get(1).getAttribute("clickable"));
        } catch (WebDriverException e) {
            return false;
        }
    }

    public boolean goToThisWeekShown() {
        return hasText(GO_TO_THIS_WEEK, Duration.ofSeconds(2));
    }

    /** "Go to this week"; true once the range changed back and it has loaded. */
    public boolean goToThisWeek() {
        String before = weekLabel() + " · " + rangeLabel();
        if (!tapText(GO_TO_THIS_WEEK)) return false;
        return waitRangeChange(before, Duration.ofSeconds(30)) && waitBoardLoaded(Duration.ofSeconds(30));
    }

    public boolean search(String query) {
        WebElement f = null;
        try {
            List<WebElement> fs = driver.findElements(By.className("android.widget.EditText"));
            if (!fs.isEmpty()) f = fs.get(0);
        } catch (WebDriverException ignored) {
        }
        if (f == null) return false;
        try {
            f.click();
            f.clear();
            if (!query.isEmpty()) f.sendKeys(query);
            hideKeyboard();
            pause(1000);
            return true;
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** `No crew match “<query>”.` (curly quotes) for a search that finds nobody. */
    public boolean noMatchShown(String query) {
        return hasText("No crew match “" + query + "”.", Duration.ofSeconds(5))
                || hasTextContaining("No crew match", Duration.ofSeconds(2));
    }

    public boolean emptyWeekShown() {
        return hasText(EMPTY_WEEK, Duration.ofSeconds(2));
    }

    /** Status pills on the list right now (texts from the known set). */
    public List<String> statusPills() {
        List<String> out = new ArrayList<>();
        for (String t : screenTexts()) {
            if (KNOWN_STATUSES.contains(t) || t.matches("[A-Z][a-z]+_[a-z_]+")) out.add(t);
        }
        return out;
    }

    /** Department group headers: an UPPERCASE title (the row count sits next to it). */
    public List<String> departmentHeaders() {
        List<String> out = new ArrayList<>();
        for (String t : screenTexts()) {
            if (t.length() > 2 && t.equals(t.toUpperCase()) && t.matches(".*[A-Z].*")
                    && !t.matches(WEEK_RX) && !KPI_LABELS.contains(t) && !t.equals("PAYROLL MANAGEMENT")) {
                out.add(t);
            }
        }
        return out;
    }

    public boolean crewListed(String name) {
        return hasText(name, Duration.ofSeconds(3)) || scrollToText(name);
    }

    /**
     * The status pill on a crew member's board row (the pill sits right of the name /
     * designation column, level with it), or "" — a known label or a raw one ("Final_approved").
     */
    public String rowPill(String name) {
        if (!crewListed(name)) return "";
        Rectangle n = rectOf(text(name));
        if (n == null) return "";
        int mid = n.getY() + n.getHeight();
        try {
            for (WebElement e : driver.findElements(textMatches("[A-Z][a-z]+(_[a-z_]+)?|—"))) {
                Rectangle r = e.getRect();
                String t = String.valueOf(e.getText()).trim();
                if (r.getX() > n.getX() + n.getWidth() && Math.abs(r.getY() + r.getHeight() / 2 - mid) < 70
                        && (KNOWN_STATUSES.contains(t) || t.contains("_"))) {
                    return t;
                }
            }
        } catch (WebDriverException ignored) {
        }
        return "";
    }

    /** Steps the board back (never forward: it stops at this week) to the week starting {@code startLabel} ("17 Nov"). */
    public boolean stepBackTo(String startLabel, int maxSteps) {
        for (int i = 0; i <= maxSteps; i++) {
            if (rangeLabel().startsWith(startLabel + " ")) return true;
            if (!previousWeek()) return false;
        }
        return false;
    }

    /** Opens a crew member's week (tap the name; the row card is the clickable parent). */
    public boolean openCrew(String name) {
        if (!scrollToText(name)) return false;
        if (!tapText(name)) return false;
        waitNoSpinner(Duration.ofSeconds(30));
        return hasText("DAILY BREAKDOWN", Duration.ofSeconds(15)) || hasText("Time Card unavailable.", Duration.ofSeconds(2));
    }

    /** Opens the first crew row listed (the first text right after a department header). */
    public String openFirstCrew() {
        List<String> texts = screenTexts();
        List<String> headers = departmentHeaders();
        for (int i = 0; i < texts.size(); i++) {
            if (headers.contains(texts.get(i))) {
                // header, count, then the first row: initials, name, designation, pill
                for (int j = i + 1; j < Math.min(texts.size(), i + 6); j++) {
                    String t = texts.get(j);
                    if (t.matches("\\d+") || t.length() <= 2 || KNOWN_STATUSES.contains(t)) continue;
                    if (openCrew(t)) return t;
                    break;
                }
            }
        }
        return "";
    }

    // ---------------- board: detail ----------------

    public boolean isDetail() {
        return hasText("DAILY BREAKDOWN", Duration.ofSeconds(3));
    }

    public List<String> kpiLabelsShown() {
        List<String> shown = new ArrayList<>();
        for (String k : KPI_LABELS) if (hasText(k, Duration.ofSeconds(1))) shown.add(k);
        return shown;
    }

    /** "N days" next to DAILY BREAKDOWN. */
    public String daysCount() {
        return firstTextMatching("\\d+ days?");
    }

    public boolean weeklyAllowancesSectionShown() {
        return scrollToText("WEEKLY ALLOWANCES & RENTALS");
    }

    /** An open day card's time box ("CREW CALL · TIME IN" / "UNIT WRAP · TIME OUT"). */
    public boolean dayTimeBoxShown() {
        return hasText("CREW CALL · TIME IN", Duration.ofSeconds(2)) && hasText("UNIT WRAP · TIME OUT", Duration.ofSeconds(1));
    }

    /** Toggles the day card with this full day name ("Monday" …). */
    public boolean toggleDay(String dayName) {
        if (!scrollToText(dayName)) return false;
        return tapText(dayName);
    }

    /** Write-action labels visible right now (must be none on the read-only board). */
    public List<String> writeActionsShown() {
        List<String> found = new ArrayList<>();
        List<String> texts = screenTextsScrolled(6);
        for (String a : WRITE_ACTIONS) if (texts.contains(a)) found.add(a);
        return found;
    }
}
