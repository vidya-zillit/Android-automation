package com.zillit.automation.pages;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.Rectangle;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tools → CREW DOOD (bottomNav/tools/crewdood, XML views with ids; origin/development, 21 Nov).
 *
 * <p>One activity: the crew list ({@code listPane}: search "Role or name", "All depts", "Days off &amp; holidays",
 * "Export", the RecyclerView {@code list} of department headers {@code deptName}/"b/t booked" and person rows
 * {@code name}/{@code role}/{@code days} "N days" or "–" with a canvas {@code dayBar}). A person's days and the
 * Days off &amp; holidays editor are fragments drawn over the list in {@code detailContainer}, so the list's views
 * stay in the tree and ids repeat ({@code name}, {@code monthTitle}): every read here goes through one page-source
 * snapshot ({@link Tree}) scoped to {@code listPane} or {@code detailContainer}.
 *
 * <p>Day codes are readable only on a person's page ({@code badge}: SW / W / WF / SWF / OFF / HOL, "" unbooked).
 * The editor's month is a canvas: a day is tapped by position (28 dp header, 44 dp rows + 4 dp gap, 7 columns,
 * Monday first). Toasts (save result, export refusal, "You no longer have access to Crew DOOD.") aren't readable on
 * Android 12+, so the cases assert on state.
 */
public class CrewDoodPage extends IdScreenPage {

    public static final String[] TOOL_NAMES = {"Crew DOOD"}; // matched case-insensitively (Tools search and row)
    /** The tool's columns in the web permission grid (ios-e2e/crew-dood/web-steps.js TOOL). */
    public static final List<String> WEB_TOOL = List.of("Crew DOOD"); // the grid column match ignores case

    public static final String TITLE = "CREW DOOD";
    public static final String SEARCH_HINT = "Role or name";
    public static final String ALL_DEPTS = "All depts";
    public static final String ALL_DEPARTMENTS = "All departments";
    public static final String NO_MATCH = "No crew match your filters.";
    public static final String NO_CREW = "No crew on this project yet.";
    public static final String LOAD_FAILED = "Couldn't load the Crew DOOD. Check your connection and try again.";
    public static final String CALENDAR = "Days off & holidays";
    public static final String CAL_HINT = "One calendar for the whole project. Nobody is booked on a day off or a holiday — not even a shoot day.";
    public static final String WEEK_HELP = "Tap a weekday to select or deselect it as a weekly day off";
    public static final String NEED_WORKING_DAY = "Leave at least one working day in the week.";
    public static final String NO_HOLIDAYS = "No holidays yet. Tap dates on the calendar to add one.";
    public static final String RANGE_EXISTS = "Every day in that range is already a holiday.";
    public static final String PICK_END = "tap end date";
    public static final List<String> TOGGLES = List.of("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su");
    public static final List<String> WEEKDAYS = List.of("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday");
    /** The key on a person's page: badge → meaning. */
    public static final Map<String, String> KEY = keyMap();

    private static final DateTimeFormatter MONTH_YEAR = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);
    /** scanDays: the most swipes back towards earlier days before taking the list's first day as its top (ACD-14). */
    private static final int MAX_BACK_SWIPES = 24;
    private static final DateTimeFormatter WD_D_MON_Y = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter D_MON = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter D_MON_Y = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    public CrewDoodPage(AndroidDriver driver) {
        super(driver);
    }

    private static Map<String, String> keyMap() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("SW", "Start work");
        m.put("W", "Working");
        m.put("WF", "Work finish");
        m.put("SWF", "One day");
        m.put("OFF", "Off");
        m.put("HOL", "Holiday");
        return m;
    }

    // ------------------------------------------------------------------ page-source snapshot

    /** One node of a page-source snapshot. */
    public static final class Node {
        private final Element e;

        Node(Element e) {
            this.e = e;
        }

        public String attr(String name) {
            return e.getAttribute(name);
        }

        /** The resource id's last part ("" when none). */
        public String id() {
            String r = attr("resource-id");
            int i = r.indexOf(":id/");
            return i < 0 ? "" : r.substring(i + 4);
        }

        public String text() {
            return attr("text").trim();
        }

        public String desc() {
            return attr("content-desc").trim();
        }

        public boolean selected() {
            return "true".equals(attr("selected"));
        }

        public boolean enabled() {
            return !"false".equals(attr("enabled"));
        }

        public List<Node> children() {
            List<Node> out = new ArrayList<>();
            NodeList kids = e.getChildNodes();
            for (int i = 0; i < kids.getLength(); i++) {
                if (kids.item(i) instanceof Element c) out.add(new Node(c));
            }
            return out;
        }

        /** First descendant (depth-first, document order) with this id, or null. */
        public Node find(String id) {
            for (Node c : children()) {
                if (id.equals(c.id())) return c;
                Node d = c.find(id);
                if (d != null) return d;
            }
            return null;
        }

        public List<Node> findAll(String id) {
            List<Node> out = new ArrayList<>();
            for (Node c : children()) {
                if (id.equals(c.id())) out.add(c);
                out.addAll(c.findAll(id));
            }
            return out;
        }

        /** Every non-empty text under this node, in document order. */
        public List<String> texts() {
            List<String> out = new ArrayList<>();
            for (Node c : children()) {
                if (!c.text().isEmpty()) out.add(c.text());
                out.addAll(c.texts());
            }
            return out;
        }

        public String textOf(String id) {
            Node n = find(id);
            return n == null ? "" : n.text();
        }

        /** Visible bounds on screen ("[x1,y1][x2,y2]"), or null. */
        public Rectangle bounds() {
            Matcher m = Pattern.compile("\\[(\\d+),(\\d+)]\\[(\\d+),(\\d+)]").matcher(attr("bounds"));
            if (!m.find()) return null;
            int x1 = Integer.parseInt(m.group(1)), y1 = Integer.parseInt(m.group(2));
            int x2 = Integer.parseInt(m.group(3)), y2 = Integer.parseInt(m.group(4));
            return new Rectangle(x1, y1, y2 - y1, x2 - x1);
        }
    }

    /** The whole screen as one snapshot (null when the page source can't be read). */
    public Node tree() {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            Document d = f.newDocumentBuilder().parse(new InputSource(new StringReader(driver.getPageSource())));
            return new Node(d.getDocumentElement());
        } catch (Exception e) {
            return null;
        }
    }

    private Node scope(String id) {
        Node t = tree();
        return t == null ? null : t.find(id);
    }

    /** The fragment layer (a person's page or the editor), or null when only the list shows. */
    public Node detail() {
        Node c = scope("detailContainer");
        return c == null || c.children().isEmpty() ? null : c;
    }

    private void tapNode(Node n) {
        Rectangle r = n == null ? null : n.bounds();
        if (r != null) tapAt(r.getX() + r.getWidth() / 2, r.getY() + r.getHeight() / 2);
    }

    // ------------------------------------------------------------------ list

    /** Waits for the list to settle: the skeleton gone, then rows, an empty text or the error. */
    public boolean waitList(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        pause(800);
        while (System.currentTimeMillis() < deadline) {
            Node pane = scope("listPane");
            if (pane != null && pane.find("skeleton") == null) {
                Node list = pane.find("list");
                if ((list != null && !list.children().isEmpty()) || !pane.textOf("stateText").isEmpty()) return true;
            }
            pause(600);
        }
        return false;
    }

    /** The toolbar shows the tool's (server) name — "CREW DOOD" by default — and the list has settled. */
    public boolean isList(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        boolean titled = false;
        while (!titled && System.currentTimeMillis() < deadline) {
            String t = toolbarTitle();
            for (String n : TOOL_NAMES) titled |= n.equalsIgnoreCase(t);
            if (!titled) pause(400);
        }
        return titled && waitList(timeout);
    }

    public String stateText() {
        Node pane = scope("listPane");
        return pane == null ? "" : pane.textOf("stateText");
    }

    /** A list row: a department header (header=true, count "b/t booked") or a person. */
    public record Row(boolean header, String dept, String name, String role, String days, boolean bar, String count) {
        public boolean booked() {
            return !header && days.matches("\\d+ days?");
        }

        public int dayCount() {
            Matcher m = Pattern.compile("^(\\d+) days?$").matcher(days);
            return m.find() ? Integer.parseInt(m.group(1)) : 0;
        }

        String sig() {
            return header + "|" + dept + "|" + name + "|" + role + "|" + days + "|" + count;
        }
    }

    /** The rows on screen now, top to bottom (a person before any header takes the sticky header's department). */
    public List<Row> visibleRows() {
        List<Row> out = new ArrayList<>();
        Node pane = scope("listPane");
        if (pane == null) return out;
        Node list = pane.find("list");
        if (list == null) return out;
        Node sticky = pane.find("stickyHeader");
        String dept = sticky == null ? "" : sticky.textOf("deptName");
        for (Node c : list.children()) {
            Node dn = c.find("deptName");
            if (dn != null || "deptName".equals(c.id())) {
                dept = dn != null ? dn.text() : c.text();
                out.add(new Row(true, dept, "", "", "", false, c.textOf("deptCount")));
                continue;
            }
            Node name = c.find("name");
            if (name == null) continue;
            out.add(new Row(false, dept, name.text(), c.textOf("role"), c.textOf("days"), c.find("dayBar") != null, ""));
        }
        return out;
    }

    private Rectangle listBounds() {
        Node pane = scope("listPane");
        Node list = pane == null ? null : pane.find("list");
        return list == null ? null : list.bounds();
    }

    private void swipeIn(Rectangle r, boolean towardsEnd, double share) {
        if (r == null) {
            if (towardsEnd) swipeUp(); else swipeDown();
            return;
        }
        int x = r.getX() + r.getWidth() / 2;
        int top = r.getY() + (int) (r.getHeight() * (0.5 - share / 2));
        int bottom = r.getY() + (int) (r.getHeight() * (0.5 + share / 2));
        if (towardsEnd) swipe(x, bottom, x, top); else swipe(x, top, x, bottom);
    }

    /** Every row of the list, scrolled top to bottom (as filtered now). */
    public List<Row> allRows() {
        for (int i = 0; i < 15; i++) {
            List<Row> before = visibleRows();
            swipeIn(listBounds(), false, 0.7);
            if (sigs(visibleRows()).equals(sigs(before))) break;
        }
        List<Row> acc = new ArrayList<>(visibleRows().stream().filter(r -> r.header() || !r.name().isBlank()).toList());
        int still = 0;
        for (int i = 0; i < 60 && still < 2; i++) {
            swipeIn(listBounds(), true, 0.5);
            List<Row> now = visibleRows();
            int before = acc.size();
            merge(acc, now);
            still = acc.size() == before ? still + 1 : 0;
        }
        return acc;
    }

    private static List<String> sigs(List<Row> rows) {
        return rows.stream().map(Row::sig).toList();
    }

    /**
     * Appends {@code page} to {@code acc}, skipping the longest run that repeats acc's tail. Rows are matched on what a
     * row clipped at the list's edge still shows (department and name), not on role / days: 25 Nov 02:0x, a booked row
     * (208 px) cut to its top 80 px had its name but no role, so it matched nothing and the whole screen was appended
     * again (17 people read for 12; Rudra Pratap and Purple Mob 2.0 twice, which blocked ACD-14 and ACD-10). Inside the
     * overlap the fuller copy of a row is kept; a person row with no name (a sliver) is left out.
     */
    private static void merge(List<Row> acc, List<Row> page) {
        List<Row> pg = page.stream().filter(r -> r.header() || !r.name().isBlank()).toList();
        List<String> a = acc.stream().map(CrewDoodPage::key).toList(), p = pg.stream().map(CrewDoodPage::key).toList();
        for (int k = Math.min(a.size(), p.size()); k > 0; k--) {
            if (a.subList(a.size() - k, a.size()).equals(p.subList(0, k))) {
                for (int i = 0; i < k; i++) {
                    int at = acc.size() - k + i;
                    if (filled(pg.get(i)) > filled(acc.get(at))) acc.set(at, pg.get(i));
                }
                acc.addAll(pg.subList(k, pg.size()));
                return;
            }
        }
        acc.addAll(pg);
    }

    private static String key(Row r) {
        return r.header() ? "H|" + r.dept() : "P|" + r.dept() + "|" + r.name();
    }

    private static int filled(Row r) {
        return (r.role().isBlank() ? 0 : 1) + (r.days().isBlank() ? 0 : 1) + (r.bar() ? 1 : 0) + (r.count().isBlank() ? 0 : 1);
    }

    public void search(String q) {
        typeIn("search", q);
        pause(900);
    }

    public String searchHint() {
        WebElement e = el("search");
        try {
            String h = e == null ? "" : e.getAttribute("hint");
            if (h != null && !h.isBlank() && !"null".equals(h)) return h.trim();
            return e == null ? "" : String.valueOf(e.getText()).trim();
        } catch (WebDriverException x) {
            return "";
        }
    }

    public String deptLabel() {
        Node pane = scope("listPane");
        return pane == null ? "" : pane.textOf("deptLabel");
    }

    public boolean openDeptPicker() {
        if (!tapId("deptButton")) return false;
        return shown("optionLabel", Duration.ofSeconds(6));
    }

    public List<String> deptOptions() {
        return texts("optionLabel");
    }

    /** The option whose text equals {@code name} (case-blind) gets a tick: the sheet's {@code optionCheck}. */
    public boolean pickDept(String name) {
        try {
            for (WebElement o : driver.findElements(byId("optionLabel"))) {
                if (name.equalsIgnoreCase(String.valueOf(o.getText()).trim())) {
                    o.click();
                    pause(1200);
                    return true;
                }
            }
        } catch (WebDriverException ignored) {
        }
        return false;
    }

    /** Taps the department header row (in the list, not the sticky copy). */
    public boolean tapDeptHeader(String dept) {
        Node pane = scope("listPane");
        Node list = pane == null ? null : pane.find("list");
        if (list == null) return false;
        for (Node c : list.children()) {
            Node dn = c.find("deptName");
            if (dn != null && dn.text().equalsIgnoreCase(dept)) {
                tapNode(c);
                pause(800);
                return true;
            }
        }
        return false;
    }

    /** Opens a person's page from the list (searched by name first). */
    public boolean openPerson(String name) {
        search(name);
        for (int i = 0; i < 3; i++) {
            Node pane = scope("listPane");
            Node list = pane == null ? null : pane.find("list");
            if (list != null) {
                for (Node c : list.children()) {
                    Node n = c.find("name");
                    if (n != null && n.text().equalsIgnoreCase(name)) {
                        tapNode(c);
                        return waitDetail(Duration.ofSeconds(15));
                    }
                }
            }
            pause(1000);
        }
        return false;
    }

    // ------------------------------------------------------------------ a person's page

    public boolean waitDetail(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            Node d = detail();
            if (d != null && d.find("key") != null && d.find("days") != null) return true;
            pause(400);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** {dept, name, role} of the open person's page. */
    public String[] detailHeader() {
        Node d = detail();
        if (d == null) return new String[]{"", "", ""};
        return new String[]{d.textOf("dept"), d.textOf("name"), d.textOf("role")};
    }

    /** The key's texts in order ("SW", "Start work", "W", "Working", …). */
    public List<String> keyTexts() {
        Node d = detail();
        Node k = d == null ? null : d.find("key");
        return k == null ? List.of() : k.texts();
    }

    public record Day(LocalDate date, String weekday, String label, String badge) {
    }

    /** The days on screen now (dates from the month rows / the sticky month) and each month row's "N working". */
    public record DayView(List<Day> days, Map<YearMonth, String> months) {
    }

    public DayView visibleDays() {
        List<Day> days = new ArrayList<>();
        Map<YearMonth, String> months = new LinkedHashMap<>();
        Node d = detail();
        Node list = d == null ? null : d.find("days");
        if (list == null) return new DayView(days, months);
        Node sticky = d.find("stickyMonth");
        YearMonth cur = parseMonth(sticky == null ? "" : sticky.textOf("monthTitle"));
        for (Node c : list.children()) {
            Node mt = c.find("monthTitle");
            if (mt != null || "monthTitle".equals(c.id())) {
                YearMonth m = parseMonth(mt != null ? mt.text() : c.text());
                if (m != null) {
                    cur = m;
                    months.put(m, c.textOf("monthWorking"));
                }
                continue;
            }
            Node num = c.find("dayNumber");
            if (num == null || cur == null) continue;
            try {
                int n = Integer.parseInt(num.text());
                if (n < 1 || n > cur.lengthOfMonth()) continue;
                days.add(new Day(cur.atDay(n), c.textOf("weekday"), c.textOf("dayLabel"), c.textOf("badge")));
            } catch (NumberFormatException ignored) {
            }
        }
        return new DayView(days, months);
    }

    public static YearMonth parseMonth(String s) {
        try {
            return s == null || s.isBlank() ? null : YearMonth.parse(s.trim(), MONTH_YEAR);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private Rectangle daysBounds() {
        Node d = detail();
        Node list = d == null ? null : d.find("days");
        return list == null ? null : list.bounds();
    }

    /**
     * Scrolls the open person's days until every date from {@code from} to {@code to} has been read, and returns
     * them (with the month rows seen). The page opens on today, so it scrolls up first when needed.
     */
    public Map<LocalDate, Day> scanDays(LocalDate from, LocalDate to, Map<YearMonth, String> monthsOut) {
        TreeMap<LocalDate, Day> acc = new TreeMap<>();
        boolean atTop = false, atEnd = false;
        int empty = 0, backSwipes = 0;
        for (int i = 0; i < 90; i++) {
            DayView v = visibleDays();
            for (Day x : v.days()) acc.put(x.date(), x);
            if (monthsOut != null) monthsOut.putAll(v.months());
            if (v.days().isEmpty()) {
                if (++empty >= 3) break;
                pause(600);
                continue;
            }
            // Dates before the list's first day / after its last can't be read: once an end is reached, stop wanting them.
            LocalDate lo = atTop && acc.firstKey().isAfter(from) ? acc.firstKey() : from;
            LocalDate hi = atEnd && acc.lastKey().isBefore(to) ? acc.lastKey() : to;
            boolean haveAll = true;
            for (LocalDate x = lo; !x.isAfter(hi); x = x.plusDays(1)) {
                if (!acc.containsKey(x)) {
                    haveAll = false;
                    break;
                }
            }
            if (haveAll) break;
            LocalDate first = v.days().get(0).date();
            boolean earlier = !atTop && first.isAfter(lo) && !acc.containsKey(lo);
            if (!earlier && atEnd) break;
            String before = v.days().get(0).date() + "…" + v.days().get(v.days().size() - 1).date();
            swipeIn(daysBounds(), !earlier, 0.5);
            if (earlier) backSwipes++;
            DayView after = visibleDays();
            String now = after.days().isEmpty() ? "" : after.days().get(0).date() + "…" + after.days().get(after.days().size() - 1).date();
            if (now.equals(before)) {
                // One unchanged swipe isn't the end yet: a swipe that didn't take (or landed while the list re-drew) reads
                // the same (24 Nov, ACD-10: 29–30 Sep "not read" from a page opened on November). A longer one decides.
                pause(500);
                swipeIn(daysBounds(), !earlier, 0.8);
                if (earlier) backSwipes++;
                DayView again = visibleDays();
                String twice = again.days().isEmpty() ? "" : again.days().get(0).date() + "…" + again.days().get(again.days().size() - 1).date();
                if (twice.equals(before)) {
                    if (!earlier) {
                        atEnd = true;
                    } else if (!YearMonth.from(first).isAfter(YearMonth.from(lo)) || backSwipes >= MAX_BACK_SWIPES) {
                        // 26 Nov (ACD-14): two unchanged swipes aren't the top while the list still starts in a month after the
                        // one wanted (25 Nov: the page opened on December, stopped there, and 25 Nov was never read). Only the
                        // target month showing, or the hard cap of back swipes, ends the scroll back.
                        atTop = true;
                    } else {
                        pause(800);
                    }
                }
            }
        }
        return acc;
    }

    /** Back from a person's page / the editor to the list (the toolbar's Back pops the fragment). */
    public void backToList() {
        for (int i = 0; i < 3 && detail() != null; i++) toolbarBack();
    }

    // ------------------------------------------------------------------ Days off & holidays editor

    public boolean calendarButtonEnabled() {
        WebElement b = el("calendarButton");
        try {
            return b != null && b.isEnabled();
        } catch (WebDriverException e) {
            return false;
        }
    }

    /**
     * "Days off & holidays" → the editor. Tried up to three times: right after a save the page reloads the calendar and
     * the button can stay off, or take a tap that doesn't open, for a while (24 Nov, ACD-24: "should open again").
     */
    public boolean openCalendar() {
        for (int attempt = 0; attempt < 3; attempt++) {
            long deadline = System.currentTimeMillis() + 20_000;
            while (!calendarButtonEnabled() && System.currentTimeMillis() < deadline) pause(500);
            if (tapId("calendarButton") && waitEditor(Duration.ofSeconds(10))) return true;
            if (editorOpen()) return true;
            pause(1500);
        }
        return false;
    }

    public boolean waitEditor(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (editorOpen()) return true;
            pause(400);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /**
     * The "Days off & holidays" editor is up: its toolbar's close (✕) with Save or any of its sections. The toolbar stays put
     * while the editor scrolls; "weekSummary" alone goes out of view once a holiday is added (24 Nov, ACD-24: the editor
     * was open, scrolled to the calendar, and read as closed, so "the save closed it" and "it opens again" went wrong).
     */
    public boolean editorOpen() {
        Node d = detail();
        return d != null && d.find("close") != null && (d.find("save") != null || d.find("weekSummary") != null
                || d.find("monthView") != null || d.find("holidayList") != null);
    }

    public boolean waitEditorClosed(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (!editorOpen()) return true;
            pause(500);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    private String editorText(String id) {
        Node d = detail();
        return d == null ? "" : d.textOf(id);
    }

    public String weekSummary() {
        return editorText("weekSummary");
    }

    public String weekHelp() {
        return editorText("weekHelp");
    }

    public String calendarMonthTitle() {
        return editorText("monthTitle");
    }

    public List<String> editorTexts() {
        Node d = detail();
        return d == null ? List.of() : d.texts();
    }

    /** The 7 weekday toggles, Monday first: text ("Mo") and whether it is a day off (selected). */
    public Map<String, Boolean> weekToggles() {
        Map<String, Boolean> out = new LinkedHashMap<>();
        Node d = detail();
        Node row = d == null ? null : d.find("weekDays");
        if (row == null) return out;
        for (Node t : row.children()) out.put(t.text() + "/" + t.desc(), t.selected());
        return out;
    }

    /** Taps the weekday toggle by its full name (content-desc "Monday" …). */
    public boolean tapWeekday(String fullName) {
        return tap(AppiumBy.androidUIAutomator("new UiSelector().description(\"" + q(fullName) + "\")"), Duration.ofSeconds(3));
    }

    public boolean saveEnabled() {
        Node d = detail();
        Node s = d == null ? null : d.find("save");
        return s != null && s.enabled();
    }

    public boolean saveShown() {
        Node d = detail();
        return d != null && d.find("save") != null;
    }

    public void save() {
        tapId("save");
        pause(1500);
    }

    public void closeEditor() {
        if (!tapId("close")) tapDesc("Close");
        pause(900);
    }

    private void scrollEditorTo(String id) {
        try {
            driver.findElement(AppiumBy.androidUIAutomator(
                    "new UiScrollable(new UiSelector().resourceIdMatches(\".*:id/scroll\")).setMaxSearchSwipes(8)"
                            + ".scrollIntoView(new UiSelector().resourceIdMatches(\".*:id/" + id + "\"))"));
        } catch (WebDriverException ignored) {
        }
        pause(400);
    }

    private Rectangle editorScrollBounds() {
        Node d = detail();
        Node s = d == null ? null : d.find("scroll");
        return s == null ? null : s.bounds();
    }

    public boolean goToMonth(YearMonth m) {
        scrollEditorTo("monthTitle");
        for (int i = 0; i < 30; i++) {
            YearMonth now = parseMonth(calendarMonthTitle());
            if (now == null) {
                scrollEditorTo("monthTitle");
                continue;
            }
            if (now.equals(m)) return true;
            if (!tapId(now.isBefore(m) ? "nextMonth" : "prevMonth")) return false;
            pause(400);
        }
        return false;
    }

    private double density() {
        try {
            Object info = driver.executeScript("mobile: deviceInfo");
            if (info instanceof Map<?, ?> m && m.get("displayDensity") instanceof Number n && n.doubleValue() > 0) {
                return n.doubleValue() / 160.0;
            }
        } catch (WebDriverException ignored) {
        }
        return -1;
    }

    /** Taps a day on the editor's canvas month (going to its month first). */
    public boolean tapCalendarDay(LocalDate day) {
        if (!goToMonth(YearMonth.from(day))) return false;
        YearMonth ym = YearMonth.from(day);
        int lead = ym.atDay(1).getDayOfWeek().getValue() - DayOfWeek.MONDAY.getValue();
        int rows = (lead + ym.lengthOfMonth() + 6) / 7;
        double hdp = 28 + rows * 44 + (rows - 1) * 4;
        double dens = density();
        int row = (lead + day.getDayOfMonth() - 1) / 7, col = (lead + day.getDayOfMonth() - 1) % 7;
        for (int attempt = 0; attempt < 8; attempt++) {
            Node d = detail();
            Node mv = d == null ? null : d.find("monthView");
            Rectangle r = mv == null ? null : mv.bounds();
            Rectangle sc = editorScrollBounds();
            if (r == null) {
                scrollEditorTo("monthView");
                continue;
            }
            double dn = dens > 0 ? dens : r.getHeight() / hdp;
            double full = hdp * dn;
            boolean clippedTop = sc != null && r.getY() <= sc.getY() + 2 && r.getHeight() < full - 3;
            boolean clippedBottom = !clippedTop && r.getHeight() < full - 3;
            int x = (int) (r.getX() + (col + 0.5) * r.getWidth() / 7.0);
            int y = (int) (r.getY() + (28 + row * 48 + 22) * dn);
            Node draft = d.find("draft");
            Rectangle dr = draft == null ? null : draft.bounds();
            boolean underDraft = dr != null && y > dr.getY() - 4;
            if (clippedTop) {
                swipeIn(sc, false, 0.25);
                continue;
            }
            if (clippedBottom || underDraft) {
                swipeIn(sc, true, 0.25);
                continue;
            }
            tapAt(x, y);
            pause(500);
            return true;
        }
        return false;
    }

    /** The draft panel (INVISIBLE, so absent from the tree, until a day is picked). */
    public boolean draftShown() {
        Node d = detail();
        return d != null && d.find("draft") != null && !d.textOf("draftRange").isEmpty();
    }

    public String draftRange() {
        return editorText("draftRange");
    }

    public String draftCount() {
        return editorText("draftCount");
    }

    public String draftError() {
        return editorText("draftError");
    }

    public void typeDraftName(String name) {
        typeIn("draftName", name);
    }

    public void addHoliday() {
        pause(400);
        tapId("draftAdd");
        pause(800);
    }

    public void clearDraft() {
        pause(400);
        tapId("draftClear");
        pause(800);
    }

    public String holidayCount() {
        scrollEditorTo("holidayCount");
        return editorText("holidayCount");
    }

    public record Holiday(String name, String meta, String removeDesc, String tile) {
    }

    /** The editor's holiday rows (scrolled to; the list is a plain LinearLayout, all rows in the tree). */
    public List<Holiday> holidays() {
        scrollEditorTo("holidayEmpty");
        scrollEditorTo("holidayList");
        List<Holiday> out = new ArrayList<>();
        Map<String, Holiday> seen = new LinkedHashMap<>();
        for (int i = 0; i < 6; i++) {
            Node d = detail();
            Node list = d == null ? null : d.find("holidayList");
            if (list == null) break;
            int before = seen.size();
            for (Node r : list.children()) {
                Node del = r.find("delete");
                Holiday h = new Holiday(r.textOf("name"), r.textOf("meta"), del == null ? "" : del.desc(),
                        r.textOf("tileMonth") + " " + r.textOf("tileDay"));
                if (!h.meta().isEmpty()) seen.putIfAbsent(h.meta(), h);
            }
            if (seen.size() == before && i > 0) break;
            swipeIn(editorScrollBounds(), true, 0.4);
        }
        out.addAll(seen.values());
        return out;
    }

    public boolean holidayEmptyShown() {
        scrollEditorTo("holidayEmpty");
        Node d = detail();
        return d != null && NO_HOLIDAYS.equals(d.textOf("holidayEmpty"));
    }

    /** Taps a holiday row's delete icon (content-desc "Remove {label}"); removes it from the draft at once. */
    public boolean removeHoliday(String label) {
        scrollEditorTo("holidayList");
        String want = "Remove " + label;
        for (int i = 0; i < 6; i++) {
            if (tap(desc(want), Duration.ofSeconds(1))) return true;
            swipeIn(editorScrollBounds(), true, 0.4);
        }
        return false;
    }

    /** "Tue 24 Nov 2026"; a range "24 – 26 Nov 2026", "28 Sep – 2 Oct 2026", "22 Dec 2026 – 4 Jan 2027". */
    public static String rangeLabel(LocalDate start, LocalDate end) {
        if (start.equals(end)) return WD_D_MON_Y.format(start);
        String from;
        if (start.getYear() == end.getYear() && start.getMonth() == end.getMonth()) from = String.valueOf(start.getDayOfMonth());
        else if (start.getYear() == end.getYear()) from = D_MON.format(start);
        else from = D_MON_Y.format(start);
        return from + " – " + D_MON_Y.format(end);
    }

    public static String days(int n) {
        return n + (n == 1 ? " day" : " days");
    }

    // ------------------------------------------------------------------ export

    public boolean exportEnabled() {
        WebElement b = el("exportButton");
        try {
            return b != null && b.isEnabled();
        } catch (WebDriverException e) {
            return false;
        }
    }

    public void tapExport() {
        long deadline = System.currentTimeMillis() + 20_000;
        while (!exportEnabled() && System.currentTimeMillis() < deadline) pause(500);
        tapId("exportButton");
    }

    public boolean exportProgressShown() {
        return el("exportProgress") != null;
    }

    // ------------------------------------------------------------------ adb (export file in the app cache)

    /** Runs adb against the device ("default" → the only device); returns its output ("" on failure). */
    public static String adb(String udid, String... args) {
        List<String> cmd = new ArrayList<>();
        cmd.add(Paths.get(System.getProperty("user.home"), "Library", "Android", "sdk", "platform-tools", "adb").toString());
        if (udid != null && !udid.isBlank() && !"default".equals(udid)) {
            cmd.add("-s");
            cmd.add(udid);
        }
        cmd.addAll(List.of(args));
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            StringBuilder out = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) out.append(line).append('\n');
            }
            if (!p.waitFor(60, TimeUnit.SECONDS)) p.destroyForcibly();
            return out.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** "mtime name" of each file in the app's external cache (for the export's .xlsx). */
    public static Map<String, Long> cacheFiles(String udid, String pkg) {
        Map<String, Long> out = new LinkedHashMap<>();
        String dir = "/sdcard/Android/data/" + pkg + "/cache";
        String ls = adb(udid, "shell", "stat -c '%Y %n' " + dir + "/* 2>/dev/null");
        if (!ls.matches("(?s).*\\d+ /.*")) {
            // Android 11+ may hide Android/data from the shell user: ask as the (debuggable) app instead.
            ls = adb(udid, "shell", "run-as " + pkg + " sh -c \"stat -c '%Y %n' " + dir + "/* 2>/dev/null\"");
        }
        for (String line : ls.split("\n")) {
            Matcher m = Pattern.compile("^(\\d+) (.+)$").matcher(line.trim());
            if (m.find()) out.put(m.group(2).substring(m.group(2).lastIndexOf('/') + 1), Long.parseLong(m.group(1)));
        }
        return out;
    }

    /** Back to the app after an ACTION_VIEW / chooser (Back while another package is in front, then activate). */
    public void returnToApp(String pkg) {
        for (int i = 0; i < 4; i++) {
            String cur;
            try {
                cur = driver.getCurrentPackage();
            } catch (WebDriverException e) {
                cur = "";
            }
            if (pkg.equals(cur)) return;
            back();
        }
        try {
            driver.executeScript("mobile: activateApp", Map.of("appId", pkg));
        } catch (WebDriverException ignored) {
        }
        pause(1500);
    }
}
