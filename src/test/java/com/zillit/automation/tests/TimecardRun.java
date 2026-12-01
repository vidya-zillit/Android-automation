package com.zillit.automation.tests;

import com.zillit.automation.core.KitState;
import com.zillit.automation.core.Phone;
import com.zillit.automation.pages.TimecardPage;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * This run's Time Card weeks, shared by the Time Card suites. Time cards can't be
 * deleted, so — exactly like the web and iOS kits — every run takes the next
 * number n from the web Time Card kit's counter
 * ({@code ~/Downloads/zillit-e2e/timecard/kit-state.json → runCounter}) and uses
 * week {@code 1 + 2n} back for the weekly flow (W1) and {@code 2 + 2n} back for the
 * completer (W2). Web, iOS and Android draw from one sequence and never reuse a week.
 *
 * <p>Extra weeks (22 Nov: the review and entries cases need two more): the run takes
 * a SECOND number m from the same counter, the same way, and uses that number's two
 * weeks — {@code 1 + 2m} back for the whole-week review (W3, {@link TimecardReviewTest})
 * and {@code 2 + 2m} back for auto-save, allowances and the submit rules (W4,
 * {@link TimecardEntriesTest}). No ad-hoc offsets: every week comes from a counter
 * number no other run (web, iOS or Android) holds.
 *
 * Each number is taken lazily, once per JVM, by the first case that needs it, and
 * recorded in {@code ~/Downloads/zillit-e2e/android-timecard/kit-state.json}.
 *
 * <p>24 Nov (parent session, option d): the shared counter reached 22 / 23, which put the weeks before user1's deal
 * (DM-022686, from {@link CrewDeal#FROM}). Time cards belong to their owner, so a week another platform's run used for
 * its own user is still free for user1. The four weeks are now picked BY OWNER: inside the deal, from its first week up
 * to the current one, the first week whose time card for user1 is a fresh Draft (opened on the phone: Weekly → History
 * → the week → "Submit week", no day filled, no note). Every week looked at is recorded under {@code ownerWeeks} with
 * the owner's name, so later runs step past it. The shared {@code runCounter} isn't touched any more: the run's number
 * (notes, tags) is Android's own {@code androidRunCounter}.
 */
final class TimecardRun {

    static final String KIT = "android-timecard";
    /** No week before this Monday is used (clear of the Feb–Mar weeks the web's Period Close works through). */
    /** The oldest week the run may use (Period Close locks older ones): zillit.timecardFloor, default 2026-04-06. */
    static final String FLOOR = com.zillit.automation.core.Config.get("zillit.timecardFloor").isBlank() ? "2026-04-06"
            : com.zillit.automation.core.Config.get("zillit.timecardFloor").trim();
    private static final long DAY = 24L * 3600 * 1000;
    private static Integer n;
    private static Integer m;
    private static Supplier<Phone> owner;
    private static Consumer<Phone> openTool;
    private static final Map<String, Long> picked = new LinkedHashMap<>();

    private TimecardRun() {
    }

    /** How the week picker reaches user1's Time Card: their phone and the suite's openTool. Set by each suite. */
    static synchronized void useOwner(Supplier<Phone> ownerPhone, Consumer<Phone> opener) {
        owner = ownerPhone;
        openTool = opener;
    }

    /** The run's number (note texts, tags), from Android's own counter. */
    static synchronized int number() {
        if (n == null) n = takeOwnNumber();
        return n;
    }

    static synchronized int extraNumber() {
        number();
        if (m == null) m = takeOwnNumber();
        return m;
    }

    private static int takeOwnNumber() {
        Map<String, Object> st = KitState.read(KIT);
        int now;
        if (st.get("androidRunCounter") instanceof Number c) {
            now = c.intValue();
        } else {
            int last = 0;
            if (st.get("lastRun") instanceof Map<?, ?> lr) {
                for (String k : new String[]{"run", "extraRun"}) if (lr.get(k) instanceof Number x) last = Math.max(last, x.intValue());
            }
            now = last + 1;
        }
        KitState.patch(KIT, Map.of("androidRunCounter", now + 1));
        return now;
    }

    /** UTC midnight of the Monday {@code back} weeks before this week's (Account Hub Test's pay week starts Monday). */
    static long weekStart(int back) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate monday = today.minusDays(today.getDayOfWeek().getValue() - DayOfWeek.MONDAY.getValue());
        return monday.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() - back * 7L * DAY;
    }

    /** W1: the weekly flow (fill, submit, reject, approve, lock, post). */
    static long weeklyWeek() {
        return pick("weekly");
    }

    /** W2: the completer's week (assigned "This week"). */
    static long completerWeek() {
        return pick("completer");
    }

    /** W3: assigned "All weeks", filled by the completer, returned and approved as a whole week. */
    static long reviewWeek() {
        return pick("review");
    }

    /** W4: auto-save, allowances / rentals / extras and the submit rules. */
    static long entriesWeek() {
        return pick("entries");
    }

    /** UTC midnight of this week's Monday (the week Weekly opens on). */
    static long currentWeek() {
        return weekStart(0);
    }

    static String tag() {
        return "android-" + number();
    }

    static String ymd(long startMs, int dayIndex) {
        return java.time.Instant.ofEpochMilli(startMs + dayIndex * DAY).atZone(ZoneOffset.UTC).toLocalDate().toString();
    }

    /**
     * The run's week for {@code role}: user1's newest fresh Draft week from last week back to {@link #FLOOR} (then the
     * current week), skipping weeks recorded for user1 and the run's other roles. Fails, listing every week looked at.
     */
    static synchronized long pick(String role) {
        Long have = picked.get(role);
        if (have != null) return have;
        if (owner == null || openTool == null) throw new IllegalStateException("The Time Card week picker has no phone (useOwner wasn't called)");
        Phone p = owner.get();
        String who = p.who().name();
        Set<Long> skip = new HashSet<>(picked.values());
        if (KitState.read(KIT).get("ownerWeeks") instanceof List<?> l) {
            for (Object o : l) {
                if (o instanceof Map<?, ?> w && who.equals(w.get("owner")) && w.get("start") instanceof Number st) skip.add(st.longValue());
            }
        }
        // From last week BACKWARD to FLOOR, then the current week (parent session, 24 Nov evening): Period Close has locked
        // everything through 1 Feb 2026 and each web run closes the next week, so a week left submitted but unposted from
        // February on blocks the next close. The web Time Card kit uses weeks from April on; so does Android.
        long floor = Math.max(LocalDate.parse(FLOOR).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                LocalDate.parse(CrewDeal.FROM).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli());
        List<Long> order = new ArrayList<>();
        for (int back = 1; weekStart(back) >= floor; back++) order.add(weekStart(back));
        order.add(weekStart(0));
        List<String> seen = new ArrayList<>();
        for (long wk : order) {
            if (skip.contains(wk)) continue;
            String st = probe(p, wk);
            boolean fresh = "fresh".equals(st);
            if (fresh || st.startsWith("used:")) remember(wk, who, role, fresh ? "picked for " + role : st.substring(5));
            if (fresh) {
                picked.put(role, wk);
                System.out.println(">>> Time Card " + role + " week: " + TimecardPage.weekRange(wk) + " (" + who + "'s newest fresh Draft from last week back"
                        + (wk == weekStart(0) ? "; the current week" : "") + (seen.isEmpty() ? "" : "; passed over " + seen) + ")");
                return wk;
            }
            seen.add(TimecardPage.weekRange(wk) + ": " + st);
        }
        throw new AssertionError("No fresh Draft week of " + who + " from last week back to " + FLOOR + " (or this week) for the " + role
                + " cases. Seen: " + seen);
    }

    /** Opens user1's week via History: "fresh", "used: <status>", or why it couldn't be read. */
    private static String probe(Phone p, long wk) {
        try {
            openTool.accept(p);
            TimecardPage tc = new TimecardPage(p.driver);
            if (!tc.isHub(Duration.ofSeconds(20)) && tc.hasText("MENU", Duration.ofSeconds(1))) tc.toolbarBack();
            if (!tc.isHub(Duration.ofSeconds(10)) || !tc.waitHubLoaded(Duration.ofSeconds(45))) return "the hub didn't load";
            if (!tc.openMenu() || !tc.openWeekly()) return "Weekly didn't open";
            if (!tc.openWeekViaHistory(wk)) return "not on History";
            String st = tc.bottomStatus();
            boolean rejected = tc.hasText("Rejected", Duration.ZERO);
            boolean entries = tc.hasTextContaining("~£", Duration.ofSeconds(1)) || tc.hasTextContaining("e2e note", Duration.ZERO)
                    || tc.hasTextContaining("e2e ", Duration.ZERO);
            for (int i = 0; i < 3; i++) tc.leaveWeeklyDiscarding();
            if (!"Submit week".equals(st)) return st.isEmpty() ? "status unread" : "used:" + st;
            if (rejected) return "used:Rejected";
            return entries ? "used:Draft with entries" : "fresh";
        } catch (RuntimeException e) {
            return "couldn't be read (" + String.valueOf(e.getMessage()).split("\n")[0] + ")";
        }
    }

    @SuppressWarnings("unchecked")
    private static void remember(long wk, String who, String role, String status) {
        List<Object> list = new ArrayList<>();
        if (KitState.read(KIT).get("ownerWeeks") instanceof List<?> l) list.addAll(l);
        Map<String, Object> w = new LinkedHashMap<>();
        w.put("start", wk);
        w.put("week", TimecardPage.weekRange(wk));
        w.put("owner", who);
        w.put("status", status);
        w.put("at", Instant.now().toString());
        list.add(w);
        KitState.patch(KIT, Map.of("ownerWeeks", list));
    }
}
