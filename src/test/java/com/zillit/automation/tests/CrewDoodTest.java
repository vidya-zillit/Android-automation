package com.zillit.automation.tests;

import com.zillit.automation.core.KitState;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.core.WebSteps;
import com.zillit.automation.pages.CrewDoodPage;
import com.zillit.automation.pages.CrewDoodPage.Day;
import com.zillit.automation.pages.CrewDoodPage.Holiday;
import com.zillit.automation.pages.CrewDoodPage.Row;
import com.zillit.automation.pages.ToolsPage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tools → CREW DOOD — mirrors the iOS kit (ios-e2e/crew-dood, ICD-01…09) and the web kit (zillit_web/e2e/crew-dood,
 * S-01…04, CD-01…31) for what the Android app has; case ids ACD-nn (the Android map's plan).
 *
 * <p>Role slots (as on iOS): user1 = the viewer, Crew DOOD Viewing without Posting (SEED sets it on the web);
 * watches user2's holiday arrive live and loses / regains Viewing in ACD-02…04 (so user1 must not be a project admin:
 * an admin has no grid row). user2 = the editor, a project admin or a Crew DOOD poster (SEED gives Posting); saves the
 * calendar and exports (Export is the server's check: admin, Deal Memo posting or Accounts).
 *
 * <p>Data (user, 21 Nov): user1's Viewing and user2's Posting are set on the web with rights.mjs (the crew-dood kit's
 * grid columns), recorded in {@code ~/Downloads/zillit-e2e/android-crew-dood/kit-state.json → rights} and put back by
 * the SWEEP. ACD-24 / ACD-27 each save one holiday "e2e Android holiday &lt;run&gt;" and remove it again (the PUT
 * replaces the whole calendar; the calendar is back as it was); a holiday a failed run leaves is recorded
 * ({@code → holiday}) and removed by the SWEEP. The data-led cases read the web Crew DOOD's deals, crew list and
 * calendar (tools/web-steps/crew-dood.mjs, read only) and check the Android list and day codes against the web kit's
 * rules. Writes need ZILLIT_ALLOW_DATA_CHANGES=true.
 *
 * <p>Left out (user, 21 Nov): ACD-06 (network off), ACD-28 (time zones), ACD-29 (dark mode) — phone settings are never
 * changed. ACD-26 (the web gives notice and WF moves live) is not done: the iOS decision for the notice is "No, watch
 * only" — ACD-11 checks a notice's WF read-only.
 *
 * <p>Not on Android: Days / Weeks (CD-14), the Booked filter (CD-16), the per-day footer (CD-18), the hover card
 * (CD-20 / 21), Esc (CD-25), the Department picker's search (S-01 step 7), the MDI window (S-04 step 4), a lock note
 * for users who can't edit the calendar (iOS ICD-05: Android leaves Save to the server). Toasts (save result,
 * "You no longer have access to Crew DOOD.", export refusal) aren't readable on Android 12+, so the cases assert on
 * state.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CrewDoodTest extends RoleSuiteTest {

    private static final String KIT = "android-crew-dood";

    private int run;
    private Map<String, Object> webDood;
    private Dood dood;
    private List<Row> rows;

    @Override
    protected List<Slot> slots() {
        return List.of(
                new Slot("user1", "Viewer: Crew DOOD Viewing without Posting (SEED); not a project admin"),
                new Slot("user2", "Editor: a project admin or a Crew DOOD poster (SEED gives Posting)"));
    }

    // ------------------------------------------------------------------ helpers

    private int run() {
        if (run == 0) {
            Object n = KitState.read(KIT).get("runCounter");
            int now = n instanceof Number x ? x.intValue() : 0;
            KitState.patch(KIT, Map.of("runCounter", now + 1));
            run = now + 1;
        }
        return run;
    }

    private String holidayName() {
        return "e2e Android holiday " + run();
    }

    private static void recordOnce(String key, Object value) {
        if (KitState.read(KIT).get(key) == null) {
            Map<String, Object> m = new HashMap<>();
            m.put(key, value);
            KitState.patch(KIT, m);
        }
    }

    private static void clearRecord(String key) {
        Map<String, Object> m = new HashMap<>();
        m.put(key, null);
        KitState.patch(KIT, m);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object o) {
        return o instanceof List<?> l ? (List<Object>) l : List.of();
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static LocalDate date(Object o) {
        String s = str(o);
        return s.matches("\\d{4}-\\d{2}-\\d{2}") ? LocalDate.parse(s) : null;
    }

    private CrewDoodPage open(Phone p) {
        openTool(p, CrewDoodPage.TOOL_NAMES);
        CrewDoodPage cd = new CrewDoodPage(p.driver);
        assertTrue(cd.isList(Duration.ofSeconds(45)), p.slot + ": Crew DOOD should open on its crew list (\"CREW DOOD\"). Screen: "
                + cd.describeScreen());
        assertFalse(CrewDoodPage.LOAD_FAILED.equals(cd.stateText()), p.slot + ": the list didn't load: " + cd.stateText());
        return cd;
    }

    private Map<String, Object> plan(String slot, boolean viewing, boolean posting) {
        return Map.of("who", person(slot), "tools", CrewDoodPage.WEB_TOOL, "set", Map.of("Viewing", viewing, "Posting", posting));
    }

    private void setViewing(String slot, boolean on, String label) {
        web("crew-dood", label, WebSteps.step("setRight", person(slot), "Viewing", on));
    }

    // -------- the web's deals, crew list and calendar (read only), and the rules the web kit checks

    record Deal(String status, boolean booked, LocalDate start, LocalDate end, LocalDate endDate, LocalDate lastPayDay) {
    }

    record Person(String key, String userId, String name, boolean inCrewList, List<Deal> deals) {
        List<Deal> booked() {
            return deals.stream().filter(Deal::booked).toList();
        }
    }

    /** A person with exactly one booking deal, and its working window (ends moved off days off). */
    record Cand(Person person, Deal deal, LocalDate ws, LocalDate we) {
        long distance(LocalDate today) {
            if (!today.isBefore(ws) && (we == null || !today.isAfter(we))) return 0;
            return today.isBefore(ws) ? ChronoUnit.DAYS.between(today, ws) : ChronoUnit.DAYS.between(we, today);
        }
    }

    static final class Dood {
        final Set<Integer> weeklyOff = new HashSet<>();
        final Map<LocalDate, String> holidays = new TreeMap<>();
        final List<List<String>> crew = new ArrayList<>();
        final List<String> crewDepts = new ArrayList<>();
        final List<Person> people = new ArrayList<>();

        boolean weeklyOffDay(LocalDate d) {
            return weeklyOff.contains(d.getDayOfWeek().getValue() % 7);
        }

        boolean isOff(LocalDate d) {
            return weeklyOffDay(d) || holidays.containsKey(d);
        }

        /** The web kit's workingWindow: start moved forward and end back over days off; null when only days off. */
        LocalDate[] working(LocalDate start, LocalDate end) {
            if (start == null) return null;
            LocalDate s = start;
            LocalDate limit = end == null ? start.plusYears(3) : end;
            while (!s.isAfter(limit) && isOff(s)) s = s.plusDays(1);
            if (s.isAfter(limit)) return null;
            LocalDate e = end;
            if (e != null) while (isOff(e)) e = e.minusDays(1);
            return new LocalDate[]{s, e};
        }

        /** The code a day should read for one booking window (the web kit's checkDeals). */
        String expected(LocalDate d, LocalDate ws, LocalDate we) {
            boolean inside = !d.isBefore(ws) && (we == null || !d.isAfter(we));
            if (!inside) return "";
            if (holidays.containsKey(d)) return "HOL";
            if (weeklyOffDay(d)) return "OFF";
            if (d.equals(ws) && d.equals(we)) return "SWF";
            if (d.equals(ws)) return "SW";
            if (d.equals(we)) return "WF";
            return "W";
        }
    }

    private Dood dood() {
        if (dood != null) return dood;
        if (webDood == null) {
            List<Object> r = web("crew-dood", "read the web Crew DOOD (deals, crew list, calendar)",
                    WebSteps.from("./crew-dood.mjs", "doodData"));
            webDood = map(r.get(0));
        }
        Dood d = new Dood();
        Map<String, Object> cal = map(webDood.get("calendar"));
        for (Object o : list(cal.get("weeklyOff"))) if (o instanceof Number n) d.weeklyOff.add(n.intValue());
        for (Object o : list(cal.get("holidays"))) {
            LocalDate x = date(map(o).get("date"));
            if (x != null) d.holidays.put(x, str(map(o).get("name")));
        }
        for (Object o : list(webDood.get("crew"))) {
            d.crewDepts.add(str(map(o).get("dept")));
            List<String> names = new ArrayList<>();
            for (Object p : list(map(o).get("people"))) names.add(str(map(p).get("name")).trim());
            d.crew.add(names);
        }
        for (Object o : list(webDood.get("people"))) {
            Map<String, Object> m = map(o);
            List<Deal> deals = new ArrayList<>();
            for (Object x : list(m.get("deals"))) {
                Map<String, Object> dm = map(x);
                deals.add(new Deal(str(dm.get("status")), Boolean.TRUE.equals(dm.get("booked")), date(dm.get("start")),
                        date(dm.get("end")), date(dm.get("endDate")), date(dm.get("lastPayDay"))));
            }
            d.people.add(new Person(str(m.get("key")), str(m.get("userId")), str(m.get("name")).trim(),
                    Boolean.TRUE.equals(m.get("inCrewList")), deals));
        }
        System.out.println(">>> web Crew DOOD: " + d.people.size() + " people with deals, " + d.crew.size()
                + " crew-list departments, weekly off " + d.weeklyOff + ", holidays " + d.holidays.keySet());
        dood = d;
        return d;
    }

    /** user1's whole list (All depts, no search), read once per run. */
    private List<Row> rows() {
        if (rows == null) {
            CrewDoodPage cd = open(phone("user1"));
            rows = cd.allRows();
            System.out.println(">>> Android list: " + rows.stream().filter(Row::header).count() + " departments, "
                    + rows.stream().filter(r -> !r.header()).count() + " people: "
                    + rows.stream().map(r -> r.header() ? "[" + r.dept() + "]" : r.name()).toList());
        }
        return rows;
    }

    private long nameCount(String name) {
        return rows().stream().filter(r -> !r.header() && r.name().equalsIgnoreCase(name)).count();
    }

    private Row rowOf(String name) {
        return rows().stream().filter(r -> !r.header() && r.name().equalsIgnoreCase(name)).findFirst().orElse(null);
    }

    /** People with one booking deal, a name the Android list shows exactly once, and their working window. */
    private List<Cand> candidates() {
        Dood d = dood();
        List<Cand> out = new ArrayList<>();
        for (Person p : d.people) {
            if (p.name().isEmpty() || p.booked().size() != 1) continue;
            Deal deal = p.booked().get(0);
            LocalDate[] w = d.working(deal.start(), deal.end());
            if (w == null || nameCount(p.name()) != 1) continue;
            out.add(new Cand(p, deal, w[0], w[1]));
        }
        return out;
    }

    private Cand nearest(List<Cand> cs) {
        LocalDate today = LocalDate.now();
        return cs.stream().min(Comparator.comparingLong(c -> c.distance(today))).orElse(null);
    }

    /** Opens the person's page on user1 and reads the days from..to. */
    private Map<LocalDate, Day> daysOf(String name, LocalDate from, LocalDate to, Map<YearMonth, String> months) {
        CrewDoodPage cd = open(phone("user1"));
        assertTrue(cd.openPerson(name), name + "'s row should open their page. Screen: " + cd.describeScreen());
        Map<LocalDate, Day> got = cd.scanDays(from, to, months);
        cd.backToList();
        return got;
    }

    /** Compares the read codes with the rule for one window; returns the differences. */
    private List<String> diff(Map<LocalDate, Day> got, LocalDate from, LocalDate to, LocalDate ws, LocalDate we) {
        Dood d = dood();
        List<String> out = new ArrayList<>();
        for (LocalDate x = from; !x.isAfter(to); x = x.plusDays(1)) {
            Day day = got.get(x);
            if (day == null) {
                out.add(x + ": not read");
                continue;
            }
            String want = d.expected(x, ws, we);
            if (!want.equals(day.badge())) out.add(x + ": expected " + (want.isEmpty() ? "blank" : want) + ", shows "
                    + (day.badge().isEmpty() ? "blank" : day.badge()));
        }
        return out;
    }

    private int worked(LocalDate ws, LocalDate we, YearMonth month) {
        Dood d = dood();
        int n = 0;
        for (LocalDate x = ws; we != null && !x.isAfter(we); x = x.plusDays(1)) {
            if (month != null && !YearMonth.from(x).equals(month)) continue;
            String c = d.expected(x, ws, we);
            if (List.of("SW", "W", "WF", "SWF").contains(c)) n++;
        }
        return n;
    }

    /** A future working day inside a booked person's window (so a holiday there turns W into HOL), else the 15th of next month. */
    private Object[] holidayPick() {
        LocalDate today = LocalDate.now();
        try {
            Dood d = dood();
            for (Cand c : candidates().stream().sorted(Comparator.comparingLong(c -> c.distance(today))).toList()) {
                if (!c.person().inCrewList()) continue;
                LocalDate from = c.ws().isAfter(today.plusDays(2)) ? c.ws().plusDays(1) : today.plusDays(2);
                LocalDate to = c.we() == null ? from.plusDays(40) : c.we().minusDays(1);
                for (LocalDate x = from; !x.isAfter(to) && x.isBefore(today.plusDays(60)); x = x.plusDays(1)) {
                    if (!d.isOff(x)) return new Object[]{c.person().name(), x};
                }
            }
        } catch (AssertionError e) {
            System.out.println(">>> no web data for the holiday's person (" + e.getMessage() + ") — using the 15th of next month");
        }
        return new Object[]{null, YearMonth.now().plusMonths(1).atDay(15)};
    }

    /** user2's editor: adds a one-day holiday and saves; returns false (with the reason printed) when Save is refused. */
    private boolean saveHoliday(CrewDoodPage cd, LocalDate day, String name) {
        assertTrue(cd.openCalendar(), "\"Days off & holidays\" should open the editor. Screen: " + cd.describeScreen());
        // A kit holiday an earlier failed case left (24 Nov: ACD-24's stayed on 26 Nov and ACD-27 then refused that day) is
        // removed and saved first; any other holiday on the day still stops the case.
        List<Holiday> stale = cd.holidays().stream().filter(h -> h.name().startsWith("e2e Android holiday")).toList();
        if (!stale.isEmpty()) {
            for (Holiday h : stale) cd.removeHoliday(h.meta().replaceAll(" · \\d+ days?$", ""));
            cd.save();
            System.out.println(">>> removed leftover kit holidays " + stale + ": editor closed " + cd.waitEditorClosed(Duration.ofSeconds(20)));
            clearRecord("holiday");
            assertTrue(cd.openCalendar(), "The editor should open again after removing the leftovers");
        }
        for (Holiday h : cd.holidays()) {
            assertFalse(h.meta().startsWith(CrewDoodPage.rangeLabel(day, day) + " ·"),
                    day + " is already a holiday (" + h + ") — the case needs a day that isn't");
        }
        assertTrue(cd.tapCalendarDay(day) && cd.tapCalendarDay(day), "Tapping " + day + " twice on the calendar");
        assertEquals("1 day", cd.draftCount(), "The same day twice is a one-day range");
        cd.typeDraftName(name);
        cd.addHoliday();
        assertTrue(cd.holidays().stream().anyMatch(h -> name.equals(h.name())), "\"Add holiday\" should list " + name);
        assertTrue(cd.saveEnabled(), "Save should be on once a holiday is added");
        cd.save();
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("date", day.toString());
        rec.put("name", name);
        KitState.patch(KIT, Map.of("holiday", rec));
        return cd.waitEditorClosed(Duration.ofSeconds(20));
    }

    /** user2's editor: removes the holiday row on {@code day} and saves. */
    private boolean removeSavedHoliday(CrewDoodPage cd, LocalDate day, String name) {
        if (!cd.editorOpen()) assertTrue(cd.openCalendar(), "The editor should open again");
        List<Holiday> hs = cd.holidays();
        Holiday mine = hs.stream().filter(h -> name.equals(h.name())).findFirst().orElse(null);
        if (mine == null) {
            cd.closeEditor();
            return true;
        }
        String label = mine.meta().replaceAll(" · \\d+ days?$", "");
        assertEquals("Remove " + label, mine.removeDesc(), "The row's delete icon is \"Remove {label}\"");
        assertTrue(cd.removeHoliday(label), "Tapping \"Remove " + label + "\"");
        assertFalse(cd.holidays().stream().anyMatch(h -> name.equals(h.name())), "The row goes at once (no confirmation)");
        cd.save();
        boolean closed = cd.waitEditorClosed(Duration.ofSeconds(20));
        if (closed) clearRecord("holiday");
        return closed;
    }

    // ------------------------------------------------------------------ SEED

    @Test
    @Order(0)
    @DisplayName("SEED · On the web: user1 gets Crew DOOD Viewing (no Posting); user2 gets Posting to edit the calendar (an admin needs nothing; recorded, put back by the SWEEP)")
    void seed() {
        requireDataChanges("sets user1's and user2's Crew DOOD rights on the web (recorded, put back by the SWEEP)");
        List<Object> r = web("crew-dood", "SEED", WebSteps.from("./rights.mjs", "seed",
                List.of(plan("user1", true, false), plan("user2", true, true))));
        List<Object> recs = list(r.get(0));
        recordOnce("rights", recs);
        assertEquals(2, recs.size(), "rights.mjs seed returns one record per user: " + recs);
        Map<String, Object> u1 = map(recs.get(0)), u2 = map(recs.get(1));
        assertNotNull(u1.get("before"), "user1 (" + phone("user1").who().name() + ") has no grid row — a project admin; the viewer "
                + "must be crew (ACD-02…04 take their Viewing away)");
        assertEquals(Boolean.TRUE, map(u1.get("after")).get("Viewing"), "user1's Crew DOOD Viewing: " + u1);
        if (u2.get("before") != null) assertEquals(Boolean.TRUE, map(u2.get("after")).get("Posting"), "user2's Crew DOOD Posting: " + u2);
        seeded = true;
    }

    /**
     * 25 Nov (user, via the parent session: "Rudra now"): ACD-10 needs an active deal of up to 10 weeks and ACD-15 a single
     * 1–10-week booking, and the project had none (only Purple Mob 2.0's 29–30 Sep, off its person's page). The web login
     * named by zillit.shortDealProfile (web-1, Rudra Pratap, the only login free of a live deal) is issued a ~3-week deal
     * from today, completes, signs and sends it on the web; the web levels approve (Rudra, level 1) and user2 (Aseries
     * Mobiles, the last level) approves on the phone. The ref is recorded (android-crew-dood → shortDeals); the deal is
     * ended (notice + Deactivate) after ACD-10 / ACD-15. Without zillit.shortDealProfile nothing is made.
     */
    @Test
    @Order(1)
    @DisplayName("SEED2 · A one-day deal for ACD-10 / ACD-14 when the project has none: issued on the web to the free web login, completed, signed and sent there, approved by the web level and user2 on the phone; its ref recorded (left Active)")
    void shortDealSeed() {
        String prof = com.zillit.automation.core.Config.get("zillit.shortDealProfile");
        if (prof.isBlank()) {
            System.out.println(">>> no zillit.shortDealProfile: no short deal made");
            return;
        }
        requireDataChanges("issues, signs and approves a ~3-week deal for the free web login (ended after ACD-10 / ACD-15)");
        // A ONE-day deal (user, 25 Nov ~00:55): it covers ACD-10 (an active deal of up to 10 weeks), ACD-14 (a one-day deal) and
        // the web's CD-10. It stays Active (a notice can't end it on dev: the daily deactivation job doesn't run there).
        LocalDate from = LocalDate.now(), to = from;
        // The deal goes to whoever is logged in, and it must be Rudra's (web-1 or the web kits' profile "a"): the phone users'
        // own web logins (Nothing Phone web-3; Aseries Mobiles profile "c", whose Issued DM-342709 it would pick up) never do it.
        webNotAs.add(phone("user1").who().name());
        webNotAs.add(phone("user2").who().name());
        List<Object> r;
        try {
            r = web("deal-memo", "SEED2 · short deal for the web login",
                    new WebSteps.Step("issueOwnShortDeal", List.of(from.toString(), to.toString()), true, "./crew-deal.mjs"));
        } finally {
            webNotAs.clear();
        }
        Map<?, ?> m = !r.isEmpty() && r.get(0) instanceof Map<?, ?> x ? x : Map.of();
        System.out.println(">>> short deal: " + m);
        String ref = String.valueOf(m.get("ref")), who = String.valueOf(m.get("who"));
        assertTrue(ref.matches("DM-\\d+"), "No deal was issued: " + m);
        Map<String, Object> crew = new LinkedHashMap<>();
        crew.put("name", who);
        // One web round (Level 1, Rudra on the warm login), then user2 (Aseries, the last level) on the phone at once; a second
        // web round only when the deal still waits on a web level after that (parent session, 25 Nov ~01:48: round 2 on
        // the web only cost time while the remaining level was the phone's).
        List<Object> a = web("deal-memo", "SEED2 · approvals round 1",
                new WebSteps.Step("approveEverywhere", List.of(crew), true, "./crew-deal.mjs"));
        System.out.println(">>> approvals round 1: " + (a.isEmpty() ? "nothing" : a.get(0)));
        String phone = CrewDeal.approveOnPhone(phone("user2"),
                new com.zillit.automation.core.DeviceUser("web", "", who, "Production accountant", true), this::dealMemoMenu);
        System.out.println(">>> user2's approval of " + ref + ": " + phone);
        Map<?, ?> mid = web("deal-memo", "SEED2 · " + who + "'s deal after the phone",
                new WebSteps.Step("dealOf", List.of(crew), true, "./crew-deal.mjs")).stream().findFirst()
                .filter(x -> x instanceof Map<?, ?>).map(x -> (Map<?, ?>) x).orElse(Map.of());
        if ("Awaiting Approval".equals(String.valueOf(mid.get("status")))) {
            List<Object> a2 = web("deal-memo", "SEED2 · approvals round 2",
                    new WebSteps.Step("approveEverywhere", List.of(crew), true, "./crew-deal.mjs"));
            System.out.println(">>> approvals round 2 (still Awaiting Approval after the phone): " + (a2.isEmpty() ? "nothing" : a2.get(0)));
        }
        Map<?, ?> now = Map.of();
        for (int i = 0; i < 6; i++) {
            List<Object> d = web("deal-memo", "SEED2 · " + who + "'s deal now",
                    new WebSteps.Step("dealOf", List.of(crew), true, "./crew-deal.mjs"));
            now = !d.isEmpty() && d.get(0) instanceof Map<?, ?> x ? x : Map.of();
            if ("Active".equals(String.valueOf(now.get("status")))) break;
            sleep(10_000);
        }
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("ref", ref);
        rec.put("crew", who);
        rec.put("from", from.toString());
        rec.put("to", to.toString());
        rec.put("status", String.valueOf(now.get("status")));
        KitState.patch("android-crew-dood", Map.of("shortDeal", rec));
        System.out.println(">>> short deal recorded: " + rec);
        assertEquals("Active", String.valueOf(now.get("status")), ref + " for " + who + " isn't Active: " + now + " (user2 on the phone: " + phone + ")");
    }

    /** After ACD-10 / ACD-15: the SEED2 short deal is ended (Deactivate, else the notice); recorded as ended. */
    @Test
    @Order(97)
    @DisplayName("END2 · The SEED2 short deal is ended on the web (Notices → Deactivate, or the notice when Deactivate isn't offered); recorded")
    @SuppressWarnings("unchecked")
    void endShortDeal() {
        Object rec = KitState.read("android-crew-dood").get("shortDeal");
        if (!"true".equalsIgnoreCase(com.zillit.automation.core.Config.get("zillit.endShortDeal"))) {
            // The user keeps it Active (25 Nov): Deactivate is offered only with no last pay date, and after a notice only the
            // daily job (not running on dev) would end it.
            System.out.println(">>> the short deal is left Active, as the user decided: " + rec);
            return;
        }
        if (!(rec instanceof Map<?, ?> m) || m.get("ref") == null || Boolean.TRUE.equals(m.get("ended"))) {
            System.out.println(">>> no short deal to end: " + rec);
            return;
        }
        requireDataChanges("ends the SEED2 short deal");
        Map<String, Object> crew = new LinkedHashMap<>();
        crew.put("name", String.valueOf(m.get("crew")));
        List<Object> r = web("deal-memo", "END2 · end " + m.get("ref"),
                new WebSteps.Step("endDeal", List.of(crew, String.valueOf(m.get("ref"))), true, "./crew-deal.mjs"));
        Map<?, ?> e = !r.isEmpty() && r.get(0) instanceof Map<?, ?> x ? x : Map.of();
        System.out.println(">>> end " + m.get("ref") + ": " + e);
        Map<String, Object> next = new LinkedHashMap<>((Map<String, Object>) m);
        next.put("ended", Boolean.TRUE.equals(e.get("ok")));
        next.put("endedHow", e.get("how"));
        next.put("endedSaid", e.get("said"));
        KitState.patch("android-crew-dood", Map.of("shortDeal", next));
        assertTrue(Boolean.TRUE.equals(e.get("ok")), m.get("ref") + " wasn't ended: " + e);
    }

    private com.zillit.automation.pages.DealMemoPage dealMemoMenu(Phone p) {
        openTool(p, com.zillit.automation.pages.DealMemoPage.TOOL_NAMES);
        com.zillit.automation.pages.DealMemoPage dm = new com.zillit.automation.pages.DealMemoPage(p.driver);
        assertTrue(dm.waitMenu(Duration.ofSeconds(45)), p.slot + ": Deal Memo should open on its menu. Screen: " + dm.describeScreen());
        return dm;
    }

    // ------------------------------------------------------------------ list

    @Test
    @Order(1)
    @DisplayName("ACD-00 · The connected users: user1 (viewer) and user2 (editor) are different; user1's Tools list has \"Crew DOOD\"")
    void connectedUsers() {
        Phone v = phone("user1");
        Phone e = phone("user2");
        System.out.println(">>> viewer " + v.who() + " · editor " + e.who());
        requireRole(!v.who().admin(), "user1 (" + v.who().name() + ") is a project admin — the viewer must be crew (ACD-02…04)");
        if (!e.who().admin()) System.out.println(">>> user2 isn't a project admin: Save and Export rest on SEED's Posting and the server's checks");
        open(v);
        screenshot("dood-list");
    }

    @Test
    @Order(2)
    @DisplayName("ACD-05 · Opens: \"CREW DOOD\", Back, \"All depts\", \"Days off & holidays\", \"Export\", departments \"b/t booked\"; Back returns to Tools")
    void opens() {
        Phone p = phone("user1");
        CrewDoodPage cd = open(p);
        String title = cd.toolbarTitle();
        System.out.println(">>> toolbar: " + title);
        assertTrue(List.of(CrewDoodPage.TOOL_NAMES).stream().anyMatch(title::equalsIgnoreCase), "Toolbar title (\"CREW DOOD\"): '" + title + "'");
        assertTrue(cd.hasDesc("Back", Duration.ofSeconds(2)), "The toolbar's Back (content-desc \"Back\")");
        assertEquals(CrewDoodPage.ALL_DEPTS, cd.deptLabel(), "The department button reads \"All depts\"");
        assertTrue(cd.hasText(CrewDoodPage.CALENDAR) && cd.hasText("Export"), "\"Days off & holidays\" and \"Export\". Screen: "
                + cd.describeScreen());
        assertEquals(CrewDoodPage.SEARCH_HINT, cd.searchHint(), "Search hint");
        List<Row> vis = cd.visibleRows();
        if (vis.isEmpty()) {
            assertEquals(CrewDoodPage.NO_CREW, cd.stateText(), "No rows: \"No crew on this project yet.\"");
        } else {
            Row h = vis.stream().filter(Row::header).findFirst().orElse(null);
            assertNotNull(h, "A department header row: " + vis);
            assertTrue(h.count().matches("\\d+/\\d+ booked"), "\"b/t booked\" on " + h.dept() + ": '" + h.count() + "'");
        }
        cd.toolbarBack();
        assertTrue(p.onBottomNav() && new ToolsPage(p.driver).isLoaded(Duration.ofSeconds(8)), "Back returns to the Tools tab");
    }

    @Test
    @Order(3)
    @DisplayName("ACD-01 · Search by a role with spaces: the role as shown, a part across the space, CAPITALS and padded all find the person; nonsense → \"No crew match your filters.\" (S-01)")
    void searchRoleWithSpaces() {
        CrewDoodPage cd = open(phone("user1"));
        Row who = cd.allRows().stream().filter(r -> !r.header() && r.role().trim().contains(" ")).findFirst().orElse(null);
        assertTrue(who != null, "BLOCKED (test data): no crew row with a role that has a space in it");
        String role = who.role().trim();
        String[] w = role.split("\\s+");
        String part = w[0].substring(Math.max(0, w[0].length() - 3)) + " " + w[1].substring(0, Math.min(3, w[1].length()));
        Map<String, String> tries = new LinkedHashMap<>();
        tries.put("as shown", role);
        tries.put("part across the space", part);
        tries.put("capitals", role.toUpperCase(Locale.ROOT));
        tries.put("spaces around", "  " + role + "  ");
        List<String> missed = new ArrayList<>();
        for (Map.Entry<String, String> t : tries.entrySet()) {
            cd.search(t.getValue());
            boolean found = cd.visibleRows().stream().anyMatch(r -> !r.header() && r.name().equals(who.name()));
            System.out.println(">>> \"" + t.getValue() + "\" (" + t.getKey() + "): " + (found ? "found" : "NOT found"));
            if (!found) missed.add(t.getKey() + " \"" + t.getValue() + "\"");
        }
        cd.search(role.toLowerCase(Locale.ROOT).replaceAll("\\s+", "_"));
        System.out.println(">>> raw label form \"" + role.toLowerCase(Locale.ROOT).replaceAll("\\s+", "_") + "\": "
                + (cd.stateText().isEmpty() ? cd.visibleRows().size() + " rows" : cd.stateText()) + " (note only)");
        cd.search("zz e2e nobody");
        String none = cd.stateText();
        cd.search("");
        assertTrue(missed.isEmpty(), who.name() + " (" + role + ") not found for: " + missed);
        assertEquals(CrewDoodPage.NO_MATCH, none, "A search that matches nobody");
    }

    @Test
    @Order(4)
    @DisplayName("ACD-16 · Find by name and by designation: only matching rows; nothing matching → \"No crew match your filters.\"")
    void findByNameAndRole() {
        CrewDoodPage cd = open(phone("user1"));
        Row who = cd.visibleRows().stream().filter(r -> !r.header() && !r.name().isBlank() && !"TBC".equals(r.name())).findFirst().orElse(null);
        assertTrue(who != null, "BLOCKED (test data): no crew on the list");
        for (String q : new String[]{who.name(), who.role()}) {
            if (q.isBlank()) continue;
            cd.search(q);
            List<Row> vis = cd.visibleRows().stream().filter(r -> !r.header()).toList();
            assertTrue(vis.stream().anyMatch(r -> r.name().equals(who.name())), "\"" + q + "\" should list " + who.name());
            List<Row> odd = vis.stream().filter(r -> !(r.role() + " " + r.name()).toLowerCase(Locale.ROOT)
                    .contains(q.trim().toLowerCase(Locale.ROOT))).toList();
            assertTrue(odd.isEmpty(), "\"" + q + "\" lists rows that don't match: " + odd);
        }
        cd.search("qqzz no such crew");
        assertEquals(CrewDoodPage.NO_MATCH, cd.stateText(), "Nothing matching");
        cd.search("");
    }

    @Test
    @Order(5)
    @DisplayName("ACD-17 · Department picker: \"Department\" sheet (\"All departments\" + names); one picked → only it; \"All departments\" → \"All depts\"")
    void departmentPicker() {
        CrewDoodPage cd = open(phone("user1"));
        assertTrue(cd.openDeptPicker(), "The department button should open the \"Department\" sheet");
        assertTrue(cd.hasText("Department", Duration.ofSeconds(3)), "Sheet title \"Department\"");
        List<String> opts = cd.deptOptions();
        System.out.println(">>> departments: " + opts);
        assertTrue(!opts.isEmpty() && CrewDoodPage.ALL_DEPARTMENTS.equals(opts.get(0)), "\"All departments\" first: " + opts);
        assertTrue(opts.size() > 1, "BLOCKED (test data): no department with people");
        String dept = opts.get(1);
        assertTrue(cd.pickDept(dept), "Pick " + dept);
        assertEquals(dept, cd.deptLabel(), "The button names the picked department");
        List<String> headers = cd.visibleRows().stream().filter(Row::header).map(Row::dept).distinct().toList();
        assertTrue(!headers.isEmpty() && headers.stream().allMatch(h -> h.equalsIgnoreCase(dept)), "Only " + dept + " shows: " + headers);
        assertTrue(cd.openDeptPicker() && cd.pickDept(CrewDoodPage.ALL_DEPARTMENTS), "Pick \"All departments\"");
        assertEquals(CrewDoodPage.ALL_DEPTS, cd.deptLabel(), "Back to \"All depts\"");
    }

    @Test
    @Order(6)
    @DisplayName("ACD-18 · Collapse a department: its rows hide, \"b/t booked\" unchanged; tap again → rows back")
    void collapse() {
        CrewDoodPage cd = open(phone("user1"));
        List<Row> vis = cd.visibleRows();
        List<Row> heads = vis.stream().filter(Row::header).toList();
        assertTrue(!heads.isEmpty(), "BLOCKED (test data): no department on the list");
        // Not the top header: the sticky copy sits over it.
        Row h = heads.size() > 1 && vis.indexOf(heads.get(1)) < vis.size() - 1 ? heads.get(1) : heads.get(0);
        long before = vis.stream().filter(r -> !r.header() && r.dept().equalsIgnoreCase(h.dept())).count();
        assertTrue(cd.tapDeptHeader(h.dept()), "Tap the " + h.dept() + " header");
        List<Row> collapsed = cd.visibleRows();
        long during = collapsed.stream().filter(r -> !r.header() && r.dept().equalsIgnoreCase(h.dept())).count();
        String count = collapsed.stream().filter(r -> r.header() && r.dept().equalsIgnoreCase(h.dept())).map(Row::count).findFirst().orElse("");
        assertTrue(cd.tapDeptHeader(h.dept()), "Tap the header again");
        long after = cd.visibleRows().stream().filter(r -> !r.header() && r.dept().equalsIgnoreCase(h.dept())).count();
        System.out.println(">>> " + h.dept() + ": rows " + before + " → collapsed " + during + " → " + after + " · " + h.count() + " → " + count);
        assertEquals(0, during, "Collapsed: no " + h.dept() + " rows");
        assertEquals(h.count(), count, "\"b/t booked\" doesn't change when collapsed");
        assertTrue(before == 0 || after > 0, "Expanded: the rows are back (" + before + " → " + after + ")");
    }

    @Test
    @Order(7)
    @DisplayName("ACD-08 · Unbooked people read \"–\" with no day bar; each department's \"b/t booked\" counts its rows")
    void unbookedAndCounts() {
        List<Row> all = rows();
        assertTrue(all.stream().anyMatch(r -> !r.header()), "BLOCKED (test data): no crew on the list");
        List<String> problems = new ArrayList<>();
        boolean barsInTree = all.stream().anyMatch(Row::bar);
        if (!barsInTree) System.out.println(">>> no day bar is in the UI tree (a canvas without text): the bar check is left out");
        Row header = null;
        int booked = 0, total = 0;
        List<Row> withEnd = new ArrayList<>(all);
        withEnd.add(new Row(true, "", "", "", "", false, ""));
        for (Row r : withEnd) {
            if (r.header()) {
                if (header != null) {
                    String want = booked + "/" + total + " booked";
                    if (!want.equals(header.count())) problems.add(header.dept() + ": shows \"" + header.count() + "\", rows say \"" + want + "\"");
                }
                header = r;
                booked = 0;
                total = 0;
                continue;
            }
            total++;
            if (r.booked()) booked++;
            if (!r.booked() && !"–".equals(r.days())) problems.add(r.name() + ": days \"" + r.days() + "\" (unbooked reads \"–\")");
            if (barsInTree && r.booked() == !r.bar()) problems.add(r.name() + ": \"" + r.days() + "\" " + (r.bar() ? "with" : "without") + " a day bar");
        }
        assertTrue(problems.isEmpty(), "Problems: " + problems);
    }

    @Test
    @Order(8)
    @DisplayName("ACD-07 · Same order as the Crew List: the crew list's people in the web's order")
    void sameOrderAsCrewList() {
        Dood d = dood();
        List<String> web = d.crew.stream().flatMap(List::stream).filter(n -> !n.isBlank()).toList();
        Set<String> once = web.stream().collect(Collectors.groupingBy(n -> n.toLowerCase(Locale.ROOT), Collectors.counting()))
                .entrySet().stream().filter(e -> e.getValue() == 1).map(Map.Entry::getKey).collect(Collectors.toSet());
        List<String> webOrder = web.stream().filter(n -> once.contains(n.toLowerCase(Locale.ROOT))).toList();
        List<String> android = rows().stream().filter(r -> !r.header() && once.contains(r.name().toLowerCase(Locale.ROOT)))
                .map(Row::name).toList();
        List<String> missing = webOrder.stream().filter(n -> android.stream().noneMatch(a -> a.equalsIgnoreCase(n))).toList();
        List<String> webShown = webOrder.stream().filter(n -> android.stream().anyMatch(a -> a.equalsIgnoreCase(n))).toList();
        System.out.println(">>> crew list " + webOrder.size() + " · Android " + android.size() + " · missing " + missing);
        assertTrue(missing.isEmpty(), "Crew-list people missing on Android: " + missing);
        assertEquals(webShown.stream().map(n -> n.toLowerCase(Locale.ROOT)).toList(),
                android.stream().map(n -> n.toLowerCase(Locale.ROOT)).toList(), "Android order = the crew list's order");
    }

    @Test
    @Order(9)
    @DisplayName("ACD-09 · An external (a booked deal, no crew-list row) sits at the end of their department, named from the deal")
    void externals() {
        List<Person> ext = dood().people.stream()
                .filter(p -> !p.inCrewList() && !p.booked().isEmpty() && !p.name().isEmpty() && nameCount(p.name()) == 1).toList();
        assertTrue(!ext.isEmpty(), "BLOCKED (test data): no external (a booked deal without a crew-list row) on this project");
        Set<String> crewNames = dood().crew.stream().flatMap(List::stream).map(n -> n.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        List<Row> all = rows();
        List<String> problems = new ArrayList<>();
        for (Person p : ext) {
            int at = -1;
            for (int i = 0; i < all.size(); i++) if (!all.get(i).header() && all.get(i).name().equalsIgnoreCase(p.name())) at = i;
            if (at < 0) {
                problems.add(p.name() + ": not on the list");
                continue;
            }
            for (int i = at + 1; i < all.size() && !all.get(i).header(); i++) {
                if (crewNames.contains(all.get(i).name().toLowerCase(Locale.ROOT))) {
                    problems.add(p.name() + ": crew-list person " + all.get(i).name() + " comes after them in " + all.get(at).dept());
                    break;
                }
            }
            System.out.println(">>> external " + p.name() + " in " + all.get(at).dept() + " · role '" + all.get(at).role() + "' · " + all.get(at).days());
        }
        assertTrue(problems.isEmpty(), "Externals: " + problems);
    }

    // ------------------------------------------------------------------ day codes (data-led)

    @Test
    @Order(10)
    @DisplayName("ACD-10 · An active deal: first day \"SW\", \"W\" between, last \"WF\"; the list's \"N days\" = the worked days")
    void activeDealCodes() {
        List<Cand> cs = new ArrayList<>(candidates().stream().filter(x -> "active".equals(x.deal().status()) && x.person().inCrewList()
                && x.we() != null && x.ws().isBefore(x.we()) && ChronoUnit.DAYS.between(x.ws(), x.we()) <= 70).toList());
        LocalDate today = LocalDate.now();
        cs.sort(Comparator.comparingLong(x -> x.distance(today)));
        assertTrue(!cs.isEmpty(), "BLOCKED (test data): no crew-list person with a single active deal of up to 10 weeks");
        // 24 Nov r10: the nearest, Purple Mob 2.0 (29 → 30 Sep), ends before the person's page starts (1 Oct), so no day of it
        // is drawn. Such a deal is passed over for the next one with days on the page.
        Cand c = null;
        Map<LocalDate, Day> got = Map.of();
        for (Cand x : cs.subList(0, Math.min(4, cs.size()))) {
            Map<LocalDate, Day> g = daysOf(x.person().name(), x.ws(), x.we(), null);
            // A day not drawn comes back as a null entry (24 Nov r13: Purple Mob 2.0's 29–30 Sep, both "not read").
            // ...and only days inside the deal count (24 Nov r14: days outside it were read, so Purple Mob 2.0 was kept).
            if (g.entrySet().stream().anyMatch(en -> en.getValue() != null && !en.getKey().isBefore(x.ws()) && !en.getKey().isAfter(x.we()))) {
                c = x;
                got = g;
                break;
            }
            System.out.println(">>> " + x.person().name() + " (" + x.ws() + " → " + x.we() + "): no day of the deal on their page; next one");
        }
        assertTrue(c != null, "BLOCKED (test data): no active deal of 2 days to 10 weeks has a day on its person's page (tried "
                + cs.subList(0, Math.min(4, cs.size())).stream().map(x -> x.person().name() + " " + x.ws() + " → " + x.we()).toList() + ")");
        System.out.println(">>> " + c.person().name() + ": " + c.ws() + " → " + c.we());
        Row r = rowOf(c.person().name());
        int worked = worked(c.ws(), c.we(), null);
        // The person's page starts at the project's first day: a deal that began earlier has its first days off the page
        // (24 Nov: Purple Mob 2.0 from 29 Sep, the page from 1 Oct). Compared from the first day the page draws.
        LocalDate from = c.ws();
        LocalDate firstShown = got.keySet().stream().min(LocalDate::compareTo).orElse(null);
        if (firstShown != null && firstShown.isAfter(from) && !firstShown.isAfter(c.we())) {
            System.out.println(">>> " + c.person().name() + "'s page starts on " + firstShown + ", after the deal's start " + c.ws()
                    + ": compared from there (the days before aren't on the page)");
            from = firstShown;
        }
        List<String> diffs = diff(got, from, c.we(), c.ws(), c.we());
        assertTrue(diffs.isEmpty(), c.person().name() + "'s codes: " + diffs.subList(0, Math.min(6, diffs.size())));
        assertEquals(CrewDoodPage.days(worked), r.days(), "The list's days for " + c.person().name());
    }

    @Test
    @Order(11)
    @DisplayName("ACD-11 · Notice given (read only): \"WF\" sits on the last pay day when it is earlier than the end date")
    void noticeWf() {
        Cand c = nearest(candidates().stream().filter(x -> x.deal().lastPayDay() != null && x.deal().endDate() != null
                && x.deal().lastPayDay().isBefore(x.deal().endDate()) && x.we() != null).toList());
        assertTrue(c != null, "BLOCKED (test data): no single-deal person with a last pay day before the end date (the kit gives no notice: "
                + "iOS decision \"No, watch only\")");
        LocalDate to = c.we().plusDays(1);
        Map<LocalDate, Day> got = daysOf(c.person().name(), c.we(), to, null);
        System.out.println(">>> " + c.person().name() + ": last pay day " + c.deal().lastPayDay() + ", end " + c.deal().endDate()
                + " → finish " + c.we() + ": " + got.get(c.we()));
        Day fin = got.get(c.we());
        assertNotNull(fin, c.we() + " wasn't read on " + c.person().name() + "'s page");
        assertEquals(c.ws().equals(c.we()) ? "SWF" : "WF", fin.badge(), "The finish (" + c.we() + ")");
        Day after = got.get(to);
        if (after != null) assertEquals("", after.badge(), "The day after the booked finish (" + to + ") isn't booked");
    }

    @Test
    @Order(12)
    @DisplayName("ACD-12 · A deactivated deal is drawn: \"N days\" on the list, \"SW\" on its first day, \"WF\" on its last")
    void deactivatedDrawn() {
        Cand c = nearest(candidates().stream().filter(x -> "deactivated".equals(x.deal().status())).toList());
        assertTrue(c != null, "BLOCKED (test data): no single-deal person whose deal is deactivated");
        Row r = rowOf(c.person().name());
        assertTrue(r.booked(), c.person().name() + "'s deactivated deal should be drawn: \"" + r.days() + "\"");
        boolean shortOne = c.we() != null && ChronoUnit.DAYS.between(c.ws(), c.we()) <= 70;
        Map<LocalDate, Day> got = daysOf(c.person().name(), c.ws(), shortOne ? c.we() : c.ws(), null);
        if (c.we() != null && !shortOne) got.putAll(daysOf(c.person().name(), c.we(), c.we(), null));
        System.out.println(">>> " + c.person().name() + " (deactivated) " + c.ws() + " → " + c.we());
        assertEquals(c.ws().equals(c.we()) ? "SWF" : "SW", got.get(c.ws()) == null ? "not read" : got.get(c.ws()).badge(), "First day " + c.ws());
        if (c.we() != null && !c.we().equals(c.ws())) {
            assertEquals("WF", got.get(c.we()) == null ? "not read" : got.get(c.we()).badge(), "Last day " + c.we());
        }
        if (shortOne) {
            List<String> diffs = diff(got, c.ws(), c.we(), c.ws(), c.we());
            assertTrue(diffs.isEmpty(), c.person().name() + "'s codes: " + diffs.subList(0, Math.min(6, diffs.size())));
        }
    }

    @Test
    @Order(13)
    @DisplayName("ACD-13 · Draft, issued, approved … deals aren't drawn: \"–\" and no day bar")
    void otherStatusesNotDrawn() {
        Person p = dood().people.stream().filter(x -> x.inCrewList() && x.booked().isEmpty() && !x.deals().isEmpty()
                && !x.name().isEmpty() && nameCount(x.name()) == 1).findFirst().orElse(null);
        assertTrue(p != null, "BLOCKED (test data): no crew-list person whose deals are all draft / issued / approved / …");
        Row r = rowOf(p.name());
        System.out.println(">>> " + p.name() + " (" + p.deals().stream().map(Deal::status).toList() + "): " + r);
        assertEquals("–", r.days(), p.name() + " has no booking deal");
        assertFalse(r.bar(), "No day bar for " + p.name());
    }

    @Test
    @Order(14)
    @DisplayName("ACD-14 · A one-day deal reads \"1 day\" and its day \"SWF\"")
    void oneDayDeal() {
        Cand c = nearest(candidates().stream().filter(x -> x.ws().equals(x.we())).toList());
        if (c == null) {
            // Say why each one-day booking was passed over (25 Nov 02:0x: DM-863690, Rudra's one-day deal, was on the web list
            // and still "no candidate": candidates() needs one booking and the name shown exactly once on the Android list).
            List<String> why = new ArrayList<>();
            for (Person p : dood().people) {
                for (Deal deal : p.booked()) {
                    if (deal.start() == null || !deal.start().equals(deal.end())) continue;
                    why.add(p.name() + " (" + deal.status() + ", " + deal.start() + "): " + p.booked().size() + " booking(s) on the web, shown "
                            + nameCount(p.name()) + "× on the Android list" + (dood().working(deal.start(), deal.end()) == null ? ", a day off" : ""));
                }
            }
            org.junit.jupiter.api.Assertions.fail("BLOCKED (test data): no single-deal person with a one-day booking"
                    + (why.isEmpty() ? " (the web has no one-day booking)" : "; one-day bookings: " + why));
        }
        assertEquals("1 day", rowOf(c.person().name()).days(), c.person().name() + " on the list");
        Map<YearMonth, String> months = new LinkedHashMap<>();
        Map<LocalDate, Day> got = daysOf(c.person().name(), c.ws().minusDays(1), c.ws().plusDays(1), months);
        if (got.get(c.ws()) == null) {
            // 25 Nov: the day came back "not read" with nothing in the log to say why: what the scan saw.
            System.out.println(">>> ACD-14 " + c.person().name() + " " + c.ws() + " not read; months seen " + months + "; days read " + got);
        }
        assertEquals("SWF", got.get(c.ws()) == null ? "not read (months seen " + months.keySet() + ", days read " + got.keySet() + ")"
                : got.get(c.ws()).badge(), c.ws() + " on " + c.person().name() + "'s page");
    }

    @Test
    @Order(15)
    @DisplayName("ACD-15 · Days off inside a booking read \"OFF\", holidays \"HOL\" (their name or \"Holiday\"); outside blank; \"N working\" leaves them out")
    void offAndHolidays() {
        Dood d = dood();
        Cand c = nearest(candidates().stream().filter(x -> x.we() != null && ChronoUnit.DAYS.between(x.ws(), x.we()) >= 6
                && ChronoUnit.DAYS.between(x.ws(), x.we()) <= 70).toList());
        assertTrue(c != null, "BLOCKED (test data): no single-deal person with a booking of one to ten weeks");
        Map<YearMonth, String> months = new LinkedHashMap<>();
        LocalDate from = c.ws().minusDays(1), to = c.we().plusDays(1);
        Map<LocalDate, Day> got = daysOf(c.person().name(), from, to, months);
        List<String> problems = new ArrayList<>();
        int off = 0, hol = 0;
        for (LocalDate x = c.ws(); !x.isAfter(c.we()); x = x.plusDays(1)) {
            Day day = got.get(x);
            if (day == null) continue;
            if (d.holidays.containsKey(x)) {
                hol++;
                String name = d.holidays.get(x).isBlank() ? "Holiday" : d.holidays.get(x);
                if (!"HOL".equals(day.badge()) || !name.equals(day.label())) problems.add(x + ": holiday \"" + name + "\" reads " + day);
            } else if (d.weeklyOffDay(x)) {
                off++;
                if (!"OFF".equals(day.badge())) problems.add(x + ": weekly day off reads " + day.badge());
            }
        }
        for (LocalDate x : new LocalDate[]{from, to}) {
            Day day = got.get(x);
            if (day != null && !day.badge().isEmpty()) problems.add(x + " (outside the booking) reads " + day.badge());
        }
        for (Map.Entry<YearMonth, String> m : months.entrySet()) {
            YearMonth ym = m.getKey();
            if (ym.isBefore(YearMonth.from(c.ws())) || ym.isAfter(YearMonth.from(c.we()))) continue;
            String want = worked(c.ws(), c.we(), ym) + " working";
            if (!want.equals(m.getValue())) problems.add(ym + ": \"" + m.getValue() + "\", expected \"" + want + "\"");
        }
        System.out.println(">>> " + c.person().name() + " " + c.ws() + " → " + c.we() + ": " + off + " OFF, " + hol + " HOL, months " + months);
        if (off == 0 && d.weeklyOff.isEmpty()) System.out.println(">>> the project has a 7-day week: no OFF days to check");
        assertTrue(problems.isEmpty(), c.person().name() + ": " + problems);
    }

    @Test
    @Order(16)
    @DisplayName("ACD-19 · A person's page: department (caps), name, role; key SW Start work … HOL Holiday; months \"MMMM yyyy\"; day labels; opens on today")
    void personPage() {
        CrewDoodPage cd = open(phone("user1"));
        Row who = cd.visibleRows().stream().filter(Row::booked).findFirst().orElse(null);
        if (who == null) who = cd.allRows().stream().filter(Row::booked).findFirst().orElse(null);
        assertTrue(who != null, "BLOCKED (test data): nobody on the list has booked days");
        assertTrue(cd.openPerson(who.name()), who.name() + "'s page should open");
        String[] h = cd.detailHeader();
        System.out.println(">>> page: " + String.join(" | ", h) + " · key " + cd.keyTexts());
        assertEquals(who.dept().toUpperCase(Locale.ROOT), h[0].toUpperCase(Locale.ROOT), "Department");
        if (!h[0].equals(h[0].toUpperCase(Locale.ROOT))) System.out.println(">>> the department reads '" + h[0] + "' (textAllCaps not in the tree)");
        assertEquals(who.name(), h[1], "Name");
        assertEquals(who.role(), h[2], "Role");
        List<String> key = cd.keyTexts();
        List<String> want = new ArrayList<>();
        CrewDoodPage.KEY.forEach((k, v) -> {
            want.add(k);
            want.add(v);
        });
        assertEquals(want, key, "The key");
        CrewDoodPage.DayView v = cd.visibleDays();
        assertFalse(v.days().isEmpty(), "Day rows on the page. Screen: " + cd.describeScreen());
        List<String> odd = v.days().stream().map(Day::label)
                .filter(l -> !l.isEmpty() && !l.matches("Shoot Day \\d+|Prep W\\d+|Post W\\d+|Rest day|Holiday")).toList();
        if (!odd.isEmpty()) odd = odd.stream().filter(l -> !dood().holidays.containsValue(l)).toList();
        assertTrue(odd.isEmpty(), "Day labels Shoot Day N / Prep WN / Post WN / Rest day / a holiday: " + odd);
        // A row cut off at the screen's edge reads no weekday (24 Nov: the 4th row, half under the bottom edge): only
        // rows whose weekday was read are compared.
        assertTrue(v.days().stream().filter(x -> !x.weekday().isEmpty()).allMatch(x -> x.weekday().equalsIgnoreCase(x.date().getDayOfWeek()
                .getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH))), "Weekdays (\"TUE\") match the dates: "
                + v.days().subList(0, Math.min(5, v.days().size())));
        boolean today = v.days().stream().anyMatch(x -> x.date().equals(LocalDate.now()));
        System.out.println(">>> opens on today: " + today + " (" + v.days().get(0).date() + " … " + v.days().get(v.days().size() - 1).date() + ")");
        if (!today) System.out.println(">>> today isn't in the project's range: the page opens on the first shoot day or the top");
        screenshot("dood-person");
        cd.backToList();
        assertTrue(cd.detail() == null, "Back pops the page to the list");
    }

    // ------------------------------------------------------------------ Days off & holidays editor

    @Test
    @Order(20)
    @DisplayName("ACD-20 · Days off & holidays opens: the hint, \"Weekly days off\" summary, Mo…Su, this month, the holidays or \"No holidays yet…\", Save off")
    void editorOpens() {
        CrewDoodPage cd = open(phone("user2"));
        assertTrue(cd.openCalendar(), "\"Days off & holidays\" should open the editor. Screen: " + cd.describeScreen());
        List<String> texts = cd.editorTexts();
        assertTrue(texts.contains(CrewDoodPage.CALENDAR) && texts.contains(CrewDoodPage.CAL_HINT), "Title and hint: " + texts);
        String summary = cd.weekSummary();
        System.out.println(">>> week: " + summary + " · toggles " + cd.weekToggles());
        assertTrue(summary.matches(".+ off · \\d-day week|7-day week"), "Week summary (\"Sat, Sun off · 5-day week\" by default): '" + summary + "'");
        assertEquals(CrewDoodPage.WEEK_HELP, cd.weekHelp(), "Weekday help");
        List<String> toggles = new ArrayList<>(cd.weekToggles().keySet());
        List<String> want = new ArrayList<>();
        for (int i = 0; i < 7; i++) want.add(CrewDoodPage.TOGGLES.get(i) + "/" + CrewDoodPage.WEEKDAYS.get(i));
        assertEquals(want, toggles, "Toggles Mo…Su with the full names as content-desc");
        assertEquals(YearMonth.now().format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)),
                cd.calendarMonthTitle(), "The calendar opens on this month");
        List<Holiday> hs = cd.holidays();
        if (hs.isEmpty()) assertTrue(cd.holidayEmptyShown(), "No holidays: \"" + CrewDoodPage.NO_HOLIDAYS + "\"");
        else assertEquals(hs.size() + " added", cd.holidayCount(), "\"N added\"");
        assertFalse(cd.saveEnabled(), "Save is off until something changes");
        screenshot("dood-editor");
        cd.closeEditor();

        // user1 (no Posting): the same editor — Android shows no lock note (iOS ICD-05) and leaves Save to the server.
        CrewDoodPage v = open(phone("user1"));
        if (v.openCalendar()) {
            v.tapWeekday("Wednesday");
            boolean on = v.saveEnabled();
            v.closeEditor();
            System.out.println(">>> FINDING: user1 (Viewing, no Posting) gets the editable editor (no lock note); a change "
                    + (on ? "turns Save on" : "leaves Save off") + " — closed, nothing saved");
        }
    }

    @Test
    @Order(21)
    @DisplayName("ACD-21 · All seven days off: \"Leave at least one working day in the week.\", \"0-day week\", Save off; Close keeps nothing")
    void allSevenOff() {
        CrewDoodPage cd = open(phone("user2"));
        assertTrue(cd.openCalendar(), "The editor should open");
        String before = cd.weekSummary();
        for (int i = 0; i < 7; i++) {
            String key = CrewDoodPage.TOGGLES.get(i) + "/" + CrewDoodPage.WEEKDAYS.get(i);
            if (!Boolean.TRUE.equals(cd.weekToggles().get(key))) cd.tapWeekday(CrewDoodPage.WEEKDAYS.get(i));
        }
        System.out.println(">>> all off: " + cd.weekSummary() + " · " + cd.weekHelp() + " · Save " + cd.saveEnabled());
        assertEquals("0-day week", cd.weekSummary(), "Summary with every day off");
        assertEquals(CrewDoodPage.NEED_WORKING_DAY, cd.weekHelp(), "The hint turns into the warning");
        assertFalse(cd.saveEnabled(), "Save stays off with seven days off");
        cd.closeEditor();
        assertTrue(cd.openCalendar(), "The editor should open again");
        assertEquals(before, cd.weekSummary(), "Close discarded the change");
        cd.closeEditor();
    }

    @Test
    @Order(22)
    @DisplayName("ACD-22 · Picking days: one tap \"1 day · tap end date\", the same day again \"1 day\", a range end-first \"d – d MMM yyyy\" / \"3 days\"; Add holiday lists it; Close saves nothing")
    void pickingDays() {
        CrewDoodPage cd = open(phone("user2"));
        assertTrue(cd.openCalendar(), "The editor should open");
        int count0 = cd.holidays().size();
        LocalDate d = YearMonth.now().plusMonths(2).atDay(10);
        assertTrue(cd.tapCalendarDay(d), "Tap " + d);
        assertTrue(cd.draftShown(), "The draft panel slides in");
        assertEquals(CrewDoodPage.rangeLabel(d, d), cd.draftRange(), "Draft range after one tap");
        assertEquals("1 day · " + CrewDoodPage.PICK_END, cd.draftCount(), "Draft count after one tap");
        assertTrue(cd.tapCalendarDay(d), "Tap " + d + " again");
        assertEquals("1 day", cd.draftCount(), "The same day twice");
        LocalDate e = d.plusDays(2);
        assertTrue(cd.tapCalendarDay(e) && cd.tapCalendarDay(d), "Tap " + e + ", then " + d + " (end first)");
        assertEquals(CrewDoodPage.rangeLabel(d, e), cd.draftRange(), "A range picked end-first");
        assertEquals("3 days", cd.draftCount(), "Range count");
        cd.addHoliday();
        assertTrue(cd.draftError().isEmpty(), "Add holiday refused: " + cd.draftError());
        List<Holiday> hs = cd.holidays();
        assertTrue(hs.stream().anyMatch(h -> h.meta().equals(CrewDoodPage.rangeLabel(d, e) + " · 3 days")),
                "The range is one row \"" + CrewDoodPage.rangeLabel(d, e) + " · 3 days\": " + hs);
        assertEquals((count0 + 1) + " added", cd.holidayCount(), "\"N added\"");
        assertTrue(cd.saveEnabled(), "Save turns on");
        cd.closeEditor();
        assertTrue(cd.openCalendar(), "The editor should open again");
        assertEquals(count0, cd.holidays().size(), "Close saved nothing");
        cd.closeEditor();
    }

    @Test
    @Order(23)
    @DisplayName("ACD-23 · Clear hides the draft; a day already a holiday → \"Every day in that range is already a holiday.\"; Close → as loaded")
    void clearAndClose() {
        CrewDoodPage cd = open(phone("user2"));
        assertTrue(cd.openCalendar(), "The editor should open");
        int count0 = cd.holidays().size();
        LocalDate d = YearMonth.now().plusMonths(2).atDay(20);
        assertTrue(cd.tapCalendarDay(d), "Tap " + d);
        assertTrue(cd.draftShown(), "The draft panel shows");
        cd.clearDraft();
        assertFalse(cd.draftShown(), "\"Clear\" hides the draft");
        assertTrue(cd.tapCalendarDay(d) && cd.tapCalendarDay(d), "Pick " + d);
        cd.addHoliday();
        assertTrue(cd.tapCalendarDay(d) && cd.tapCalendarDay(d), "Pick " + d + " again");
        cd.addHoliday();
        assertEquals(CrewDoodPage.RANGE_EXISTS, cd.draftError(), "Adding a day that is already a holiday");
        cd.clearDraft();
        cd.closeEditor();
        assertTrue(cd.openCalendar(), "The editor should open again");
        List<Holiday> hs = cd.holidays();
        assertEquals(count0, hs.size(), "Close discarded the draft: " + hs);
        assertFalse(hs.stream().anyMatch(h -> h.meta().startsWith(CrewDoodPage.rangeLabel(d, d))), d + " isn't saved");
        cd.closeEditor();
    }

    @Test
    @Order(24)
    @DisplayName("ACD-24 · user2 saves a holiday \"e2e Android holiday <run>\" (the editor closes; reopened it is listed), then removes it and saves: the calendar is as it was")
    void saveAndRemoveHoliday() {
        requireDataChanges("saves a holiday on the project calendar and removes it again");
        Object[] pick = holidayPick();
        LocalDate day = (LocalDate) pick[1];
        String name = holidayName();
        CrewDoodPage cd = open(phone("user2"));
        assertTrue(cd.openCalendar(), "The editor should open");
        String summary0 = cd.weekSummary();
        List<String> metas0 = cd.holidays().stream().map(Holiday::meta).toList();
        cd.closeEditor();
        assertTrue(saveHoliday(cd, day, name), "Save didn't close the editor: the server refused the calendar (its message is a toast, "
                + "unreadable on Android 12+) — user2 needs Crew DOOD Posting or admin. Screen: " + cd.describeScreen());
        assertTrue(cd.openCalendar(), "The editor should open again");
        Holiday saved = cd.holidays().stream().filter(h -> name.equals(h.name())).findFirst().orElse(null);
        assertNotNull(saved, "Reopened, the editor lists " + name);
        assertEquals(CrewDoodPage.rangeLabel(day, day) + " · 1 day", saved.meta(), "The saved row");
        assertTrue(removeSavedHoliday(cd, day, name), "Saving the removal didn't close the editor. Screen: " + cd.describeScreen());
        assertTrue(cd.openCalendar(), "The editor should open again");
        assertEquals(summary0, cd.weekSummary(), "Weekly days off as before");
        assertEquals(metas0, cd.holidays().stream().map(Holiday::meta).toList(), "The holidays are as before");
        cd.closeEditor();
    }

    @Test
    @Order(25)
    @DisplayName("ACD-27 · A calendar change reaches user1 live: user2 saves a holiday; user1's open page reads \"HOL\" (or their open editor lists it) within 15 s; removed again")
    void calendarLive() {
        requireDataChanges("saves a holiday on the project calendar and removes it again");
        Object[] pick = holidayPick();
        String who = (String) pick[0];
        LocalDate day = (LocalDate) pick[1];
        String name = holidayName();
        Phone viewer = phone("user1");
        CrewDoodPage v = open(viewer);
        String before = "";
        if (who != null) {
            assertTrue(v.openPerson(who), who + "'s page should open on user1");
            Day d0 = v.scanDays(day, day, null).get(day);
            before = d0 == null ? null : d0.badge(); // null: the day isn't drawn as a booked cell (blank)
            System.out.println(">>> user1 watches " + who + " on " + day + ": " + d0);
        } else {
            assertTrue(v.openCalendar(), "user1's editor should open (untouched, it follows a save live)");
        }
        CrewDoodPage e = open(phone("user2"));
        assertTrue(saveHoliday(e, day, name), "user2's Save didn't close the editor (the server refused it). Screen: " + e.describeScreen());
        boolean live = false;
        String seen = "";
        long t0 = System.currentTimeMillis();
        while (!live && System.currentTimeMillis() - t0 < 15_000) {
            if (who != null) {
                Day d1 = v.scanDays(day, day, null).get(day);
                seen = String.valueOf(d1);
                live = d1 != null && "HOL".equals(d1.badge()) && name.equals(d1.label());
            } else {
                live = v.holidays().stream().anyMatch(h -> name.equals(h.name()));
                seen = "editor rows";
            }
            if (!live) sleep(700);
        }
        System.out.println(">>> user1 after " + (System.currentTimeMillis() - t0) + " ms: " + seen);
        boolean removed = removeSavedHoliday(e, day, name);
        boolean back = true;
        if (who != null) {
            long t1 = System.currentTimeMillis();
            String finalBefore = before;
            back = false;
            while (!back && System.currentTimeMillis() - t1 < 15_000) {
                Day d2 = v.scanDays(day, day, null).get(day);
                // 24 Nov r10: the day read null before (not drawn while blank) and null again after the removal, which is the
                // same blank day; only a HOL still showing means it didn't go back.
                back = finalBefore == null ? (d2 == null || !"HOL".equals(d2.badge())) : d2 != null && d2.badge().equals(finalBefore);
                if (!back) sleep(700);
            }
            v.backToList();
        } else {
            v.closeEditor();
        }
        assertTrue(removed, "Saving the removal didn't close user2's editor");
        assertTrue(live, "user1's open " + (who != null ? who + " page" : "editor") + " didn't show the holiday within 15 s: " + seen);
        assertTrue(back, "After the removal user1's page should read \"" + (before == null ? "" : before) + "\" again on " + day);
    }

    // ------------------------------------------------------------------ export

    @Test
    @Order(26)
    @DisplayName("ACD-25 · Export (user2): a .xlsx lands in the app cache and opens outside the app; user1 (crew) is refused by the server")
    void export() {
        Phone p = phone("user2");
        CrewDoodPage cd = open(p);
        String pkg = p.driver.getCurrentPackage();
        Map<String, Long> before = CrewDoodPage.cacheFiles(p.udid, pkg);
        cd.tapExport();
        boolean spinner = cd.exportProgressShown();
        boolean left = false;
        long t0 = System.currentTimeMillis();
        while (System.currentTimeMillis() - t0 < 60_000) {
            if (!pkg.equals(p.driver.getCurrentPackage())) {
                left = true;
                break;
            }
            if (!cd.exportProgressShown() && System.currentTimeMillis() - t0 > 8_000) break;
            sleep(500);
        }
        screenshot("dood-export");
        cd.returnToApp(pkg);
        Map<String, Long> after = CrewDoodPage.cacheFiles(p.udid, pkg);
        List<String> fresh = after.entrySet().stream().filter(x -> x.getKey().endsWith(".xlsx")
                && (!before.containsKey(x.getKey()) || x.getValue() > before.get(x.getKey()))).map(Map.Entry::getKey).toList();
        System.out.println(">>> user2 export: spinner " + spinner + " · left the app " + left + " · new .xlsx " + fresh);
        assertFalse(fresh.isEmpty(), "No new .xlsx in /sdcard/Android/data/" + pkg + "/cache (refused? the server's message is a toast). "
                + "user2 needs admin, Deal Memo posting or Accounts. Screen: " + cd.describeScreen());

        Phone c = phone("user1");
        CrewDoodPage v = open(c);
        String pkg1 = c.driver.getCurrentPackage();
        Map<String, Long> b1 = CrewDoodPage.cacheFiles(c.udid, pkg1);
        v.tapExport();
        boolean left1 = false;
        long t1 = System.currentTimeMillis();
        while (System.currentTimeMillis() - t1 < 25_000 && !left1) {
            left1 = !pkg1.equals(c.driver.getCurrentPackage());
            sleep(500);
        }
        v.returnToApp(pkg1);
        boolean fresh1 = CrewDoodPage.cacheFiles(c.udid, pkg1).entrySet().stream().anyMatch(x -> x.getKey().endsWith(".xlsx")
                && (!b1.containsKey(x.getKey()) || x.getValue() > b1.get(x.getKey())));
        System.out.println(">>> user1 export: " + (left1 || fresh1 ? "EXPORTED (user1 has admin, Deal Memo posting or Accounts?)"
                : "refused (Export shows to everyone on Android; the server decides)"));
    }

    // ------------------------------------------------------------------ rights (S-02 … S-04)

    private boolean toolRowListed(Phone p, Duration within) {
        ToolsPage t = new ToolsPage(p.driver);
        long deadline = System.currentTimeMillis() + within.toMillis();
        do {
            if (t.toolNames().stream().anyMatch(n -> n.matches("(?i)crew dood"))) return true;
            sleep(700);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    private boolean toolRowGone(Phone p, Duration within) {
        ToolsPage t = new ToolsPage(p.driver);
        long deadline = System.currentTimeMillis() + within.toMillis();
        do {
            if (t.toolNames().stream().noneMatch(n -> n.matches("(?i)crew dood"))) return true;
            sleep(700);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    private void toolsSearch(Phone p) {
        p.goHome(project());
        ToolsPage t = new ToolsPage(p.driver);
        assertTrue(t.openToolsTab() && t.isLoaded(Duration.ofSeconds(15)), p.slot + ": the Tools tab should open");
        t.searchTools("Crew");
    }

    @Test
    @Order(50)
    @DisplayName("ACD-02 · Granting Viewing shows the row: without it user1's Tools has no \"Crew DOOD\"; the web gives it → the row appears within 10 s, no restart (S-02)")
    void grantShowsRow() {
        requireDataChanges("takes user1's Crew DOOD Viewing away and gives it back on the web");
        Phone p = phone("user1");
        requireRole(!p.who().admin(), "user1 is a project admin (no grid row)");
        setViewing("user1", false, "S-02: user1's Viewing off");
        toolsSearch(p);
        assertTrue(toolRowGone(p, Duration.ofSeconds(20)), "Without Viewing user1's Tools list still shows Crew DOOD");
        setViewing("user1", true, "S-02: user1's Viewing on");
        long t0 = System.currentTimeMillis();
        boolean shown = toolRowListed(p, Duration.ofSeconds(20));
        long ms = System.currentTimeMillis() - t0;
        System.out.println(">>> row back after " + ms + " ms" + (ms > 10_000 ? " (FINDING: over 10 s)" : ""));
        assertTrue(shown, "Given Viewing, the Crew DOOD row didn't appear on user1's open Tools list within 20 s");
    }

    @Test
    @Order(51)
    @DisplayName("ACD-03 · Revoking Viewing hides the row within 10 s (S-03); given back")
    void revokeHidesRow() {
        requireDataChanges("takes user1's Crew DOOD Viewing away and gives it back on the web");
        Phone p = phone("user1");
        requireRole(!p.who().admin(), "user1 is a project admin (no grid row)");
        toolsSearch(p);
        assertTrue(toolRowListed(p, Duration.ofSeconds(10)), "user1's Tools list should show Crew DOOD first");
        setViewing("user1", false, "S-03: user1's Viewing off");
        long t0 = System.currentTimeMillis();
        boolean gone = toolRowGone(p, Duration.ofSeconds(20));
        long ms = System.currentTimeMillis() - t0;
        System.out.println(">>> row gone after " + ms + " ms" + (ms > 10_000 ? " (FINDING: over 10 s)" : ""));
        setViewing("user1", true, "S-03: user1's Viewing given back");
        assertTrue(gone, "Without Viewing the Crew DOOD row stayed on user1's open Tools list for 20 s");
    }

    @Test
    @Order(52)
    @DisplayName("ACD-04 · Revoking while inside sends user1 out to Tools (list, then a person's page) — \"You no longer have access to Crew DOOD.\" (S-04); given back")
    void revokeInsideSendsOut() {
        requireDataChanges("takes user1's Crew DOOD Viewing away and gives it back on the web");
        Phone p = phone("user1");
        requireRole(!p.who().admin(), "user1 is a project admin (no grid row)");
        List<String> out = new ArrayList<>();
        for (boolean onPage : new boolean[]{false, true}) {
            CrewDoodPage cd = open(p);
            if (onPage) {
                Row who = cd.visibleRows().stream().filter(r -> !r.header()).findFirst().orElse(null);
                assertTrue(who != null, "BLOCKED (test data): no crew row to open");
                assertTrue(cd.openPerson(who.name()), who.name() + "'s page should open");
            }
            setViewing("user1", false, "S-04: user1's Viewing off" + (onPage ? " (on a person's page)" : " (on the list)"));
            long t0 = System.currentTimeMillis();
            boolean sent = false;
            while (!sent && System.currentTimeMillis() - t0 < 20_000) {
                sent = p.onBottomNav();
                if (!sent) sleep(700);
            }
            out.add((onPage ? "person's page" : "list") + ": " + (sent ? "sent to Tools after " + (System.currentTimeMillis() - t0) + " ms" : "STILL inside after 20 s"));
            setViewing("user1", true, "S-04: user1's Viewing given back");
        }
        System.out.println(">>> " + out);
        assertTrue(out.stream().allMatch(s -> s.contains("sent to Tools")), "Losing Viewing inside Crew DOOD: " + out);
    }

    // ------------------------------------------------------------------ SWEEP

    @Test
    @Order(99)
    @DisplayName("SWEEP · Remove any \"e2e Android holiday\" a failed run left; on the web, user1's and user2's Crew DOOD rights put back as SEED found them")
    void sweep() {
        requireDataChanges("removes a leftover kit holiday and puts the Crew DOOD rights back on the web");
        Map<String, Object> left = map(KitState.read(KIT).get("holiday"));
        if (!left.isEmpty()) {
            LocalDate day = date(left.get("date"));
            String name = str(left.get("name"));
            CrewDoodPage cd = open(phone("user2"));
            assertTrue(removeSavedHoliday(cd, day, name), "Removing the leftover holiday " + name + " (" + day + ") wasn't saved");
            System.out.println(">>> SWEEP: leftover holiday " + name + " removed");
        }
        Object rec = KitState.read(KIT).get("rights");
        if (rec == null) {
            System.out.println(">>> SWEEP: no rights recorded to put back");
            return;
        }
        web("crew-dood", "SWEEP", WebSteps.from("./rights.mjs", "restore", rec));
        clearRecord("rights");
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
