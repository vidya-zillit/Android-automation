package com.zillit.automation.tests;

import com.zillit.automation.core.KitState;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.core.WebSteps;
import com.zillit.automation.pages.AdDashboardPage;
import com.zillit.automation.pages.AdDashboardPage.ScheduleCard;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tools → AD DASHBOARD — mirrors the web kit (zillit_web/e2e/ad-dashboard) and the iOS kit
 * (ios-e2e/ad-dashboard) scenario by scenario, for what the Android app has (user, 22 Nov: "make
 * sure all web, ios and android cases matches … do not wait for my confirmation").
 *
 * <p>Roles (no static users; whoever is logged in on the device is the slot's user): user1 = a crew
 * viewer WITHOUT the AD Dashboard's Posting; user2 = the AD, WITH Posting. SEED sets both on the web
 * (recorded); the SWEEP puts them back. Accountant / admin steps run on the web; everything the phone
 * can do runs on the phone.
 *
 * <p>Data (user decisions 21–22 Nov; every write behind ZILLIT_ALLOW_DATA_CHANGES=true):
 * <ul>
 *   <li>AAD-12/13: one external artiste per run ("e2e Android Extra Run…", example.com email), blocked
 *       and unblocked. Android has no Register Delete, so it STAYS (recorded in
 *       {@code ~/Downloads/zillit-e2e/android-ad-dashboard/kit-state.json → externalArtistes}).</li>
 *   <li>AAD-14: one Independent Film Rate changed, saved and put back as recorded ({@code rateBefore};
 *       the SWEEP puts it back if a run broke in between). AAD-15…18 open and read the rest of Rates &amp;
 *       Config (day types, allowances / fees, pay rules, unions); their editors are exercised and left
 *       unsaved. The web kit's AD-31…35 add and its sweep removes.</li>
 *   <li>Days: today's day belongs to the web kit (it submits it once a day). Like iOS, Android books on
 *       TOMORROW (AAD-19: the run's artiste via Add Extras → Tomorrow; it stays, Android has no "Remove
 *       from the list"). The launcher's Attendance / Additionals run today only (AttendanceViewModel.kt:41),
 *       so tomorrow is run from Shoot Schedule → UPCOMING → the "SHOOT DAY" runner, whose Attendance rows
 *       carry the same marks (LiveDayActivity.kt:44-56). "Mark present" stamps the phone's clock (today) on
 *       another day's row, so "present" uses "Time ▾" 07:30 (the web's AD-43 time). The web kit leaves its
 *       own tomorrow booking (AD-41) unmarked and calls everyone in only on today's day (AD-43), so AAD-21
 *       marks only the kit's own artiste, then wraps it at 17:30: tomorrow becomes a day the web kit submits,
 *       and the server refuses a present artiste without an out time. The Additionals tile is toggled on
 *       and back off.</li>
 *   <li>AAD-23 (decision 22 Nov): the newest past day nobody submitted is called in (07:30), wrapped
 *       (17:30) and submitted with user2's typed name ("Submit Day &amp; Post PO", no confirmation; it can't
 *       be undone and stays). The agency POs it raises (one per agency + currency, PENDING) are recorded in
 *       {@code android-ad-dashboard → adPOs} for the web sweep, which deletes the kit's agency POs in
 *       Account Hub → Purchase Orders. With no such day under PAST the case fails saying so.</li>
 *   <li>AAD-24 (decision 22 Nov, "Write it, keep the rows"): ONE CSV row per run ("e2e AndCsv&lt;stamp&gt;", an example.com
 *       email, the web kit's "e2e Agency", General SA) through Artistes Onboarding → Upload → Agency Upload. Android's
 *       import puts it in the Register (Pending) AND on TODAY's list (AgencyUploadViewModel.kt:78 → POST
 *       /import/commit-today); it stays (no Register Delete). The web kit then marks it present with everyone else
 *       (AD-43), wraps it out (AD-13) and submits it with the day; its agency line goes on the kit agency's PO, which the
 *       web sweep deletes. Recorded in {@code csvRows}. When today is already submitted, Agency Upload should say so and
 *       add to the register only (as the web does); Android has no such check and the server adds the row to any day,
 *       so the case fails saying so and imports nothing.</li>
 *   <li>AAD-06 / AAD-08 read what the web kit made today (its kept agency "e2e Agency" and artiste
 *       "e2e AgencySA": the "Agency · CUR" row, the "Purchase Order — e2e Agency" card, the agency PO in the
 *       PO / Payroll Queue). Android never creates them.</li>
 * </ul>
 *
 * <p>Not in the Android app / not written:
 * <ul>
 *   <li>No Direct PAYE CSV: Agency Upload imports every row as an agency artiste (server artiste-import.js
 *       rowToPayload engagement_type 'agency'); AAD-24 checks it to the user's rule and fails, like web AD-39.</li>
 *   <li>A future day's "Read only — this shoot day is in the future." doesn't exist on Android: the runner
 *       locks only submitted / approved / published days or a user without Posting (LiveDayActivity.kt:422);
 *       AAD-20 checks it to the user's rule and fails with what the phone shows.</li>
 *   <li>Non-union rentals: Non-union Rates has day rates, day types, pay breakdown and allowances / fees
 *       only (RatesConfigActivity.kt:483-484); AAD-16 fails with what it shows (like web AD-33).</li>
 *   <li>The Distribution List is e-mailed when a report is published ("The project users a published report
 *       is e-mailed to.", strings_ad_b.xml adui_b_rc_perm_dist_sub), not when a day is submitted.</li>
 *   <li>Unlike the web, Additionals IS a Run Current Day section on Android, in the live flow too
 *       (LiveDayActivity.kt:89-93,186). Its tiles come from the artiste's saved deal
 *       (AdditionalsViewModel.kt:65-66), so a Rates &amp; Config allowance shows only on artistes saved after it
 *       ("… configure the union / non-union rates and save the artiste first.").</li>
 *   <li>No Register Delete, no Unverify, no "Remove from the list"; no Today's List PDF / Excel export.</li>
 * </ul>
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AdDashboardTest extends RoleSuiteTest {

    private static final String KIT = "android-ad-dashboard";
    private static final String WEB_KIT = "ad-dashboard";
    /** The web kit's kept agency and its artiste (zillit_web/e2e/ad-dashboard/ad.js KIT_AGENCY / KIT_AGENCY_SA). */
    private static final String KIT_AGENCY = "e2e Agency";
    private static final String KIT_AGENCY_SA = "e2e AgencySA";
    private static final Pattern AGENCY_PO_REF = Pattern.compile("PO-D\\d+-\\d{8}-\\d+");

    /** This run's external artiste (AAD-12), blocked and unblocked by AAD-13, booked on tomorrow by AAD-19. */
    private String extraLast;

    /** The AD Dashboard's columns in the web permission grid (zillit_web/e2e/ad-dashboard/ad.js TOOL). */
    static final List<String> AD_TOOL = List.of("AD Dashboard", "AD Dashboards", "Ad Dashboard");

    /** Keeps the FIRST unrestored record (a SEED after a missed SWEEP must not overwrite what to put back). */
    static void recordOnce(String kit, String key, Object value) {
        if (KitState.read(kit).get(key) == null) {
            java.util.Map<String, Object> m = new java.util.HashMap<>();
            m.put(key, value);
            KitState.patch(kit, m);
        }
    }

    static void clearRecord(String kit, String key) {
        java.util.Map<String, Object> m = new java.util.HashMap<>();
        m.put(key, null);
        KitState.patch(kit, m);
    }

    @Test
    @Order(0)
    @DisplayName("SEED · On the web: user1 views the AD Dashboard without Posting; user2 has Posting (recorded; the SWEEP puts both back)")
    void seed() {
        requireDataChanges("sets user1's and user2's AD Dashboard rights on the web");
        List<Object> r = web("ad-dashboard", "SEED", WebSteps.from("./rights.mjs", "seed", List.of(
                Map.of("who", person("user1"), "tools", AD_TOOL, "set", Map.of("Viewing", true, "Posting", false)),
                Map.of("who", person("user2"), "tools", AD_TOOL, "set", Map.of("Viewing", true, "Posting", true)))));
        recordOnce(KIT, "rights", r.get(0));
        seeded = true;
    }

    @Override
    protected List<Slot> slots() {
        return List.of(
                new Slot("user1", "Viewer without the AD Dashboard's Posting (crew)"),
                new Slot("user2", "AD with the AD Dashboard's Posting"));
    }

    private AdDashboardPage home(Phone p) {
        openTool(p, AdDashboardPage.TOOL_NAMES);
        AdDashboardPage ad = new AdDashboardPage(p.driver);
        assertTrue(ad.isHome(Duration.ofSeconds(20)), p.slot + ": AD Dashboard should open on Reports / Artistes. Screen: "
                + ad.describeScreen());
        return ad;
    }

    private AdDashboardPage artistes(Phone p) {
        AdDashboardPage ad = home(p);
        assertTrue(ad.openSection("Artistes"), "The Artistes card should open the launcher");
        return ad;
    }

    private AdDashboardPage row(Phone p, String row, String title) {
        AdDashboardPage ad = artistes(p);
        assertTrue(ad.openRow(row, title), "\"" + row + "\" should open " + title + ". Screen: " + ad.describeScreen());
        return ad;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> kitArtiste() {
        Object c = KitState.read(WEB_KIT).get("cArtiste");
        return c instanceof Map<?, ?> m ? (Map<String, Object>) m : null;
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static LocalDate tomorrow() {
        return today().plusDays(1);
    }

    /** "Mon 23 Nov" — a Shoot Schedule card's date (AdScheduleAdapter.kt shortWhen, UTC, Locale.UK). */
    private static String cardDate(LocalDate d) {
        return DateTimeFormatter.ofPattern("EEE dd MMM", Locale.UK).format(d);
    }

    /** The web kit submitted today's day (its kit-state submittedDays). */
    private boolean webSubmittedToday() {
        Object days = KitState.read(WEB_KIT).get("submittedDays");
        String t = today().toString();
        // Per project, as the web kit's submittedToday (ad.js): an entry without a project is Account Hub Test's
        // (25 Nov: Account Hub Test's submitted day made AAD-24 in ZT Temp Account think its open day was submitted).
        String here = project();
        return days instanceof List<?> l && l.stream().anyMatch(d -> d instanceof Map<?, ?> m && t.equals(String.valueOf(m.get("date")))
                && here.equalsIgnoreCase(m.get("project") == null ? "Account Hub Test" : String.valueOf(m.get("project"))));
    }

    /** The web kit's kept agency artiste (AD-38), or null when it isn't recorded. */
    private static String webAgencyArtiste() {
        Object a = KitState.read(WEB_KIT).get("agencyArtiste");
        return a == null ? null : String.valueOf(a);
    }

    /** Today's agency PO refs the web kit recorded and its sweep hasn't deleted yet (adPOs). */
    private static List<String> webAgencyPosToday() {
        Object refs = KitState.read(WEB_KIT).get("adPOs");
        String ymd = today().toString().replace("-", "");
        List<String> out = new ArrayList<>();
        if (refs instanceof List<?> l) for (Object r : l) if (String.valueOf(r).contains(ymd)) out.add(String.valueOf(r));
        return out;
    }

    /** This run's external artiste, else the newest one an earlier run left (Android can't delete them). */
    private String extraName() {
        if (extraLast != null) return "e2e Android Extra " + extraLast;
        Object cur = KitState.read(KIT).get("externalArtistes");
        if (cur instanceof List<?> l && !l.isEmpty() && l.get(l.size() - 1) instanceof Map<?, ?> m) return String.valueOf(m.get("name"));
        return null;
    }

    @SuppressWarnings("unchecked")
    private static void append(String key, Object value) {
        Object cur = KitState.read(KIT).get(key);
        List<Object> list = cur instanceof List<?> l ? new ArrayList<>((List<Object>) l) : new ArrayList<>();
        list.add(value);
        KitState.patch(KIT, Map.of(key, list));
    }

    /** Money / amount text → number ("£1,100.00" → 1100.0; "" → 0). */
    private static double amount(String s) {
        String d = s == null ? "" : s.replaceAll("[^0-9.]", "");
        try {
            return d.isEmpty() ? 0 : Double.parseDouble(d);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static boolean sameAmount(String a, String b) {
        return Math.abs(amount(a) - amount(b)) < 0.005;
    }

    @Test
    @Order(1)
    @DisplayName("AAD-01 · The AD (user2): Reports (Wrap Report, SAG-Aftra Exhibit G) and Artistes (SCHEDULE / ARTISTES / SHOOT DAY, 14 rows); Budget is \"Coming Soon\"")
    void shell() {
        Phone p = phone("user2");
        AdDashboardPage ad = home(p);
        assertTrue(ad.openSection("Reports"), "The Reports card should open");
        assertTrue(ad.hasText("Wrap Report") && ad.hasText("SAG-Aftra Exhibit G"),
                "Reports lists Wrap Report and SAG-Aftra Exhibit G. Screen: " + ad.describeScreen());
        ad.toolbarBack();
        assertTrue(ad.openSection("Artistes"), "The Artistes card should open");
        for (String g : new String[]{"SCHEDULE", "ARTISTES", "SHOOT DAY"}) {
            assertTrue(ad.scrollToText(g), "Group header " + g + " expected");
        }
        ad.scrollToTop();
        List<String> rows = ad.sectionRows();
        System.out.println(">>> Artistes launcher: " + rows);
        List<String> missing = AdDashboardPage.ARTISTE_ROWS.stream().filter(r -> !rows.contains(r)).toList();
        assertTrue(missing.isEmpty(), "Launcher rows missing: " + missing);
        assertTrue(ad.budgetComingSoon(), "Budget opens \"Coming Soon\" on Android");
        screenshot("ad-launcher");
    }

    @Test
    @Order(2)
    @DisplayName("AAD-02 · Without Posting (user1): Add Extras says so; the artiste page has no Edit / Block / Verify; Submit Day can't submit")
    void withoutPosting() {
        Phone p = phone("user1");
        AdDashboardPage ad = artistes(p);
        List<String> rows = ad.sectionRows();
        System.out.println(">>> user1 launcher: " + rows);
        if (rows.contains("Run Current Day") || rows.contains("Artistes Onboarding") || rows.contains("Rates & Config")) {
            System.out.println("!!! FINDING: Android lists Run Current Day / Artistes Onboarding / Rates & Config to a user "
                    + "without Posting (web and iOS hide them)");
        }
        assertTrue(ad.openRow("Add Extras", "ADD EXTRAS"), "Add Extras should open");
        String lock = ad.addExtrasLock();
        System.out.println(">>> user1 Add Extras lock: '" + lock + "'");
        requireRole(lock.equals(AdDashboardPage.NO_POSTING) || !ad.addFormShown(), p.who().name()
                + " can post in the AD Dashboard (a missing rights row counts as Posting on Android; an admin always can)");
        assertEquals(AdDashboardPage.NO_POSTING, lock, "Add Extras should explain the missing Posting right");
        assertFalse(ad.addFormShown(), "No add form without Posting");
        ad.toolbarBack();

        Map<String, Object> c = kitArtiste();
        if (ad.openRow("Artiste Register", "ARTISTE REGISTER")) {
            ad.waitLoaded(Duration.ofSeconds(30), "list");
            String key = c == null ? "" : String.valueOf(c.get("code"));
            boolean opened = !key.isEmpty() ? ad.openArtiste(key) : false;
            if (!opened && !ad.registerNames().isEmpty()) opened = ad.openArtiste(ad.registerNames().get(0));
            if (opened) {
                List<String> actions = ad.artisteActions();
                System.out.println(">>> user1 artiste actions: " + actions);
                assertTrue(actions.isEmpty(), "Without Posting the artiste page offers no actions, found " + actions);
                ad.toolbarBack();
            }
            if (ad.addArtisteButtonShown()) {
                System.out.println("!!! FINDING: the Register's \"+\" (Add artiste) shows without Posting (web hides it)");
            }
            ad.toolbarBack();
        }
        assertTrue(ad.openRow("Submit Day", "SUBMIT DAY"), "Submit Day should open");
        String banner = ad.submitBanner();
        System.out.println(">>> user1 Submit Day banner: " + banner);
        assertFalse(ad.submitEnabled(), "Without Posting, \"Submit Day & Post PO\" must not be enabled");
        screenshot("ad-without-posting");
    }

    @Test
    @Order(3)
    @DisplayName("AAD-03 · Register (user2): count, a search that finds nothing, the Filters sheet (Onboarding = Verified → only Verified), the web kit's artiste and their page; no Delete")
    void register() {
        AdDashboardPage ad = row(phone("user2"), "Artiste Register", "ARTISTE REGISTER");
        assertTrue(ad.waitLoaded(Duration.ofSeconds(30), "list"), "The Register should load");
        System.out.println(">>> register: " + ad.registerCount());
        assertTrue(ad.registerCount().matches("\\d+ artistes?"), "\"N artistes\" expected, got '" + ad.registerCount() + "'");
        assertTrue(ad.addArtisteButtonShown(), "The AD has \"+\" (Add artiste)");
        assertFalse(ad.hasText("Delete", Duration.ofSeconds(1)), "Android has no Register Delete");

        ad.typeIn("search", "zz-no-artiste-" + (System.currentTimeMillis() % 100000));
        assertTrue(ad.hasText("No artistes match your search or filters.", Duration.ofSeconds(6)),
                "A search that finds nobody should say so. Screen: " + ad.describeScreen());
        ad.typeIn("search", "");

        assertTrue(ad.openFilters(), "Filters should open its sheet");
        List<String> onboarding = ad.pickerOptions("fOnboarding");
        System.out.println(">>> onboarding facet: " + onboarding);
        assertTrue(onboarding.containsAll(List.of("All onboarding", "Verified", "Pending", "Draft", "Blocked")),
                "Onboarding facet options, got " + onboarding);
        assertTrue(ad.pickFacet("fOnboarding", "Verified"), "Pick Onboarding = Verified");
        ad.applyFilters();
        List<String> statuses = ad.registerStatuses();
        System.out.println(">>> statuses with Verified filter: " + statuses);
        assertTrue(statuses.stream().allMatch("Verified"::equals), "Only Verified artistes after the filter: " + statuses);
        ad.resetFilters();

        Map<String, Object> c = kitArtiste();
        assertNotNull(c, "The web AD Dashboard kit hasn't recorded its artiste (ad-dashboard kit-state cArtiste, AD-03): "
                + "run the web kit first");
        String name = String.valueOf(c.get("name")), code = String.valueOf(c.get("code"));
        assertTrue(ad.openArtiste(code), "The web kit's artiste " + name + " (" + code + ") should be in the Register");
        assertEquals(name, ad.textOf("avName"), "The artiste page should name " + name);
        System.out.println(">>> " + name + ": status=" + ad.textOf("avStatusPill") + " type=" + ad.textOf("avRecordType")
                + " actions=" + ad.artisteActions());
        assertTrue(ad.scrollToText("Onboarding progress"), "The Onboarding progress section should show");
        assertFalse(ad.hasText("Unverify", Duration.ofSeconds(1)), "Android has no Unverify");
        screenshot("ad-register-artiste");
    }

    @Test
    @Order(4)
    @DisplayName("AAD-04 · Add Extras (user2): Today / Tomorrow, the roster picker; \"Create & Add\" without names adds nobody")
    void addExtrasForm() {
        AdDashboardPage ad = row(phone("user2"), "Add Extras", "ADD EXTRAS");
        String lock = ad.addExtrasLock();
        assertTrue(ad.hasText("Today") && ad.hasText("Tomorrow"), "The shoot-day selector offers Today / Tomorrow");
        if (lock.startsWith("This day is submitted")) {
            System.out.println(">>> today is submitted (\"" + lock + "\") — checking the form on Tomorrow (selecting writes nothing)");
            assertTrue(ad.tapId("dayTomorrow"), "\"Tomorrow\" should be selectable");
            lock = ad.addExtrasLock();
            assertTrue(ad.textOf("dayLabel").startsWith("Tomorrow · "), "Tomorrow is selected: " + ad.textOf("dayLabel"));
        } else {
            assertTrue(ad.textOf("dayLabel").startsWith("Today · "), "Today is selected: " + ad.textOf("dayLabel"));
        }
        assertEquals("", lock, "Add Extras should be open to user2 (the AD, with Posting)");
        int before = ad.texts("tName").size();
        assertTrue(ad.tapId("existingPicker"), "\"Existing artiste\" should open the roster picker");
        boolean picker = ad.hasText("Select artiste", Duration.ofSeconds(6));
        ad.back();
        assertTrue(picker, "The roster picker \"Select artiste\" should open");
        assertEquals("Create & Add", ad.buttonText("submitBtn"), "With nobody picked the button reads \"Create & Add\"");
        assertTrue(ad.tapId("submitBtn"), "Create & Add should be tappable");
        assertTrue(ad.shown("addForm", Duration.ofSeconds(3)), "Without names the form stays (\"First and last name are required\")");
        ad.scrollToTop(); // the form sits below the day's list: count the list from the top (24 Nov: read 0 from the form)
        assertEquals(before, ad.texts("tName").size(), "Nobody may be added to the day");
    }

    @Test
    @Order(5)
    @DisplayName("AAD-05 · Today's List (user2): KPIs, search, category filter, Export (share sheet, closed), a row's sheet (not marked)")
    void todaysList() {
        AdDashboardPage ad = row(phone("user2"), "Today's List", "TODAY'S LIST");
        ad.waitLoaded(Duration.ofSeconds(30), "list", "tName");
        System.out.println(">>> today: total=" + ad.kpi("kpiTotal") + " present=" + ad.kpi("kpiPresent")
                + " pending=" + ad.kpi("kpiPending") + " absent=" + ad.kpi("kpiAbsent") + " strip=" + ad.textOf("dayStrip"));
        assertTrue(ad.textOf("dayStrip").startsWith("Today"), "The day strip reads \"Today · …\"");
        for (String k : new String[]{"kpiTotal", "kpiPresent", "kpiPending", "kpiAbsent"}) {
            assertTrue(ad.kpi(k).matches("\\d+"), k + " should be a number: '" + ad.kpi(k) + "'");
        }
        assertTrue(ad.hasText("Day Report & Vouchers", Duration.ofSeconds(2)), "\"Day Report & Vouchers\" chip expected");
        List<String> names = ad.todayNames();
        if (names.isEmpty()) {
            assertTrue(ad.hasText("No extras on today's list", Duration.ofSeconds(3)), "Empty day says so");
            return;
        }
        assertTrue(ad.exportOpensChooser(), "Export should open the system share sheet (CSV)");
        assertTrue(ad.openTodaySheet(names.get(0)), "A row should open its day sheet");
        List<String> kv = ad.sheetKvLabels();
        System.out.println(">>> sheet for " + names.get(0) + ": " + kv);
        assertTrue(kv.containsAll(List.of("Artiste Ref", "Category", "Engagement")), "Sheet rows expected, got " + kv);
        ad.closeSheet();
        ad.typeIn("search", "zz-nobody");
        assertTrue(ad.todayNames().isEmpty(), "A search that finds nobody empties the list");
        screenshot("ad-today");
    }

    @Test
    @Order(6)
    @DisplayName("AAD-06 · Submit Day (user2): today's banner; once the web kit has submitted today, it reads submitted and signed, read-only, with \"Direct PAYE · CUR\", \"Agency · CUR\" and the \"Purchase Order — e2e Agency\" card")
    void submitDayReadOnly() {
        AdDashboardPage ad = row(phone("user2"), "Submit Day", "SUBMIT DAY");
        String banner = ad.submitBanner();
        System.out.println(">>> Submit Day banner: " + banner + " | signed=" + ad.textOf("signedMeta"));
        String today = today().toString();
        if (webSubmittedToday()) {
            assertTrue(banner.contains("submitted"), "The web kit submitted today: the banner should say so: " + banner);
            assertTrue(ad.textOf("signedMeta").contains("signature"), "The sign-off should read \"Typed signature · …\"");
            assertFalse(ad.submitEnabled(), "A submitted day can't be submitted again");
            String agencySa = webAgencyArtiste();
            if (agencySa == null) {
                System.out.println(">>> the web kit has no agency artiste recorded (AD-38) — the agency rows are not asserted");
            } else {
                // The web kit books its kept agency artiste every run (AD-42), so the day has an agency group (AD-45).
                List<String[]> summary = ad.summaryRows();
                ad.scrollToTop();
                List<String> page = ad.submitPageTexts();
                List<String> rows = summary.stream().map(r -> String.join(" | ", r)).toList();
                System.out.println(">>> Day Summary " + rows + " | page " + page);
                assertTrue(rows.stream().anyMatch(r -> r.startsWith("Direct PAYE")), "A \"Direct PAYE · CUR\" row expected: " + rows);
                assertTrue(rows.stream().anyMatch(r -> r.matches("Agency( · [A-Z]{3})? \\| \\d+ across \\d+ agenc(y|ies) \\| .*")),
                        "An \"Agency · CUR\" row (\"n across k agencies\") expected — the web kit booked " + agencySa + ": " + rows);
                assertTrue(page.contains("Purchase Order — " + KIT_AGENCY), "A \"Purchase Order — " + KIT_AGENCY
                        + "\" card expected. Page: " + page);
                assertTrue(page.contains(agencySa), "The agency card should list " + agencySa + ". Page: " + page);
                assertTrue(page.stream().anyMatch(t -> t.startsWith("PO TOTAL")), "The agency card's \"PO TOTAL · CUR · N ARTISTE(S)\". Page: " + page);
            }
        } else {
            System.out.println(">>> the web kit hasn't submitted today (" + today + ") — banner checked only");
            assertFalse(banner.isEmpty() && !ad.hasText("No artistes on today's list yet.", Duration.ofSeconds(1)),
                    "Submit Day should show its banner or the empty text");
        }
        screenshot("ad-submit-day");
    }

    @Test
    @Order(7)
    @DisplayName("AAD-07 · Attendance, Run Current Day and Shoot Schedule (user2) render; nothing is marked")
    void dayScreens() {
        Phone p = phone("user2");
        AdDashboardPage ad = row(p, "Attendance", "ATTENDANCE");
        ad.waitLoaded(Duration.ofSeconds(30), "header", "count");
        assertTrue(ad.hasText("Mark arrivals", Duration.ofSeconds(5)), "Attendance header \"Mark arrivals\"");
        System.out.println(">>> attendance " + ad.textOf("count") + " · " + ad.textOf("notMarked"));
        ad.toolbarBack();
        assertTrue(ad.openRow("Run Current Day", "RUN CURRENT DAY"), "Run Current Day should open");
        for (String cell : new String[]{"Attendance", "Mid-Day", "Wrap", "Additionals"}) {
            assertTrue(ad.hasText(cell, Duration.ofSeconds(5)), "Day Progress cell " + cell);
        }
        // 24 Nov build: Day Progress shows four phases ("2 of 4 phases complete") and no "Submit" (Submit Day is its own row).
        assertTrue(ad.hasText("Submit", Duration.ofSeconds(3)), "FINDING: Day Progress has no \"Submit\" phase (the web's Day Progress reads "
                + "Attendance / Mid-Day / Wrap / Submit; this build shows " + ad.textOf("phaseCount") + ", ending with Additionals)");
        System.out.println(">>> run day: " + ad.textOf("runTitle") + " · " + ad.textOf("phaseCount"));
        ad.toolbarBack();
        assertTrue(ad.openRow("Shoot Schedule", "SHOOT SCHEDULE"), "Shoot Schedule should open");
        ad.waitLoaded(Duration.ofSeconds(30), "tSection", "tTitle");
        List<String> sections = ad.texts("tSection");
        System.out.println(">>> schedule sections: " + sections + " days " + ad.texts("tTitle"));
        assertTrue(!sections.isEmpty() || ad.hasText("No shoot days yet", Duration.ofSeconds(2)),
                "TODAY / UPCOMING / PAST sections or \"No shoot days yet\"");
        screenshot("ad-day-screens");
    }

    @Test
    @Order(8)
    @DisplayName("AAD-08 · PO / Payroll Queue (user2): Agency POs, Direct PAYE payroll queue, pending items; today's payroll run and the web kit's \"e2e Agency\" PO once it has submitted today")
    void poQueue() {
        AdDashboardPage ad = row(phone("user2"), "PO / Payroll Queue", "PO / PAYROLL QUEUE");
        ad.waitLoaded(Duration.ofSeconds(30), "poRef", "prLabel", "hName");
        assertTrue(ad.hasTextContaining("Agency POs", Duration.ofSeconds(5)) || ad.hasText("AGENCY POS", Duration.ofSeconds(2)),
                "\"Agency POs\" section expected. Screen: " + ad.describeScreen());
        List<String> agencies = ad.textsScrolled("poAgency", 6);
        List<String> refs = ad.textsScrolled("poRef", 6);
        List<String> payroll = ad.textsScrolled("prLabel", 8);
        assertTrue(ad.scrollToTextMatching("(?i)direct paye.*payroll queue"), "\"Direct PAYE — payroll queue\" expected");
        System.out.println(">>> POs " + refs + " agencies " + agencies + " payroll " + payroll + " on hold " + ad.texts("hName"));
        if (webSubmittedToday()) {
            assertTrue(payroll.stream().anyMatch(l -> l.matches("(?i)shoot day \\d+ payroll.*")),
                    "The web kit submitted today: its day should be in the Direct PAYE payroll queue (web AD-16). Payroll runs: " + payroll);
        }
        List<String> webPos = webAgencyPosToday();
        if (!webPos.isEmpty()) {
            assertTrue(agencies.contains(KIT_AGENCY), "The web kit's agency PO " + webPos + " (" + KIT_AGENCY
                    + ") should be under Agency POs (web AD-16). Agencies: " + agencies + " refs " + refs);
        } else if (webSubmittedToday() && webAgencyArtiste() != null) {
            System.out.println(">>> the web kit submitted today with its agency artiste, but its sweep already deleted the agency PO "
                    + "(ad-dashboard adPOs is empty) — not asserted");
        }
    }

    @Test
    @Order(9)
    @DisplayName("AAD-09 · Reports (user2): Wrap Report list (All / Drafts / Published, today's row) and SAG-Aftra Exhibit G list; nothing created")
    void reports() {
        Phone p = phone("user2");
        AdDashboardPage ad = home(p);
        assertTrue(ad.openSection("Reports"), "Reports should open");
        assertTrue(ad.openRow("Wrap Report", "WRAP REPORT"), "Wrap Report list should open");
        ad.waitLoaded(Duration.ofSeconds(30), "rName");
        for (String chip : new String[]{"All", "Drafts", "Published"}) {
            assertTrue(ad.hasText(chip, Duration.ofSeconds(3)), "Chip " + chip);
        }
        assertTrue(ad.hasText("＋ Create report", Duration.ofSeconds(2)), "\"＋ Create report\" expected (not tapped)");
        System.out.println(">>> wrap reports " + ad.reportNames() + " " + ad.reportStatuses() + " today=" + ad.reportTodayShown());
        ad.typeIn("search", "zz-no-report");
        assertTrue(ad.reportNames().isEmpty(), "A search that finds nothing empties the list");
        ad.toolbarBack();
        assertTrue(ad.openRow("SAG-Aftra Exhibit G", "SAG-AFTRA EXHIBIT G"), "Exhibit G list should open");
        ad.waitLoaded(Duration.ofSeconds(30), "rName");
        assertTrue(ad.hasText("＋ Create SAG-Aftra Exhibit G", Duration.ofSeconds(3)), "Exhibit G create button expected (not tapped)");
    }

    @Test
    @Order(10)
    @DisplayName("AAD-10 · Artiste Queries (user2): All / Active / Resolved and a search that finds nothing")
    void queries() {
        AdDashboardPage ad = row(phone("user2"), "Artiste Queries", "QUERIES");
        ad.waitLoaded(Duration.ofSeconds(30), "qTitle", "emptyTitle");
        for (String seg : new String[]{"segAll", "segActive", "segResolved"}) {
            assertTrue(ad.shown(seg, Duration.ofSeconds(3)), "Segment " + seg);
        }
        System.out.println(">>> queries " + ad.textOf("segAll") + " / " + ad.textOf("segActive") + " / " + ad.textOf("segResolved"));
        ad.typeIn("search", "zz-no-query-" + (System.currentTimeMillis() % 1000));
        assertTrue(ad.hasText("No matches", Duration.ofSeconds(6)), "A search that finds nothing says \"No matches\"");
    }

    @Test
    @Order(11)
    @DisplayName("AAD-11 · Rates & Config and Agency (user2): the five sections, distribution list, Save off with no change; agency tabs and empty search")
    void ratesAndAgency() {
        Phone p = phone("user2");
        AdDashboardPage ad = row(p, "Rates & Config", "RATES & CONFIG");
        ad.waitLoaded(Duration.ofSeconds(30), "statSections");
        for (String s : new String[]{"Permissions & Distribution", "Voucher Fields", "Registered Agencies",
                "Non-union Rates", "Union Pay Breakdown"}) {
            assertTrue(ad.scrollToText(s), "Section \"" + s + "\" expected");
        }
        ad.scrollToTop();
        if (ad.scrollToText("The project users a published report is e-mailed to.")) {
            System.out.println("!!! FINDING: the Distribution List is e-mailed when a REPORT is published (its copy says so), "
                    + "not when a day is submitted (user, 22 Nov). Recipients: " + ad.childTexts("distChips"));
        }
        assertFalse(ad.submitEnabledId("saveConfigBtn"), "\"Save changes\" must be off with no change");
        ad.toolbarBack();
        assertTrue(ad.openRow("Agency", "AGENCY"), "Agency should open");
        ad.waitLoaded(Duration.ofSeconds(30), "vendorName");
        assertTrue(ad.shown("tabAll", Duration.ofSeconds(3)) && ad.shown("tabVerified", Duration.ofSeconds(1)),
                "All / Verified / Unverified tabs expected");
        ad.typeIn("agencySearch", "zz-no-agency");
        assertTrue(ad.hasText("No agencies match this search.", Duration.ofSeconds(6)), "Empty agency search says so");
    }

    @Test
    @Order(12)
    @DisplayName("AAD-12 · An external artiste per run (user2): Register \"+\" → Manual → External → \"Save & add to list\" → listed Pending (stays: no Delete on Android)")
    void createExternalArtiste() {
        requireDataChanges("creates this run's external artiste — Android can't delete it");
        AdDashboardPage ad = row(phone("user2"), "Artiste Register", "ARTISTE REGISTER");
        assertTrue(ad.waitLoaded(Duration.ofSeconds(30), "list"), "The Register should load");
        assertTrue(ad.addArtisteButtonShown(), "user2 (the AD) should have \"+\" (Add artiste) in the Register. Screen: "
                + ad.describeScreen());
        String stamp = DateTimeFormatter.ofPattern("yyyyMMddHHmm").format(LocalDateTime.now(ZoneOffset.UTC));
        String first = "e2e Android Extra";
        String last = "Run" + stamp;
        String email = "e2e.android.extra." + stamp + "@example.com";
        assertTrue(ad.openAddArtiste(), "\"+\" should open Artistes Onboarding on its Manual tab. Screen: " + ad.describeScreen());
        assertTrue(ad.createExternalArtiste(first, last, email, "General SA"),
                "\"Save & add to list\" should create the artiste and close the form (\"Artiste created · <ref>\"): " + ad.createError()
                        + ". Screen: " + ad.describeScreen());
        assertTrue(ad.waitToolbarTitle("ARTISTE REGISTER", Duration.ofSeconds(10)), "Back on the Register after saving");
        extraLast = last;
        record(first + " " + last, email);
        assertTrue(ad.registerLists(last), "The Register should list " + first + " " + last);
        assertTrue(ad.openArtiste(last), "The new artiste's page should open");
        assertEquals("Pending", ad.textOf("avStatusPill"), "\"Save & add to list\" makes the artiste Pending");
        assertEquals("External", ad.textOf("avRecordType"), "Record type External");
        System.out.println(">>> created " + first + " " + last + " · " + ad.textOf("avRef"));
        screenshot("ad-external-artiste");
    }

    @Test
    @Order(13)
    @DisplayName("AAD-13 · Block, then unblock the run's artiste (user2): \"Block artiste\" → Blocked (only Unblock, no Edit / Verify) → Unblock → Pending")
    void blockAndUnblock() {
        requireDataChanges("blocks and unblocks this run's external artiste");
        String name = extraName();
        assertNotNull(name, "No Android external artiste to block: AAD-12 didn't create one and none is recorded in " + KIT);
        String key = name.substring(name.lastIndexOf(' ') + 1);
        AdDashboardPage ad = row(phone("user2"), "Artiste Register", "ARTISTE REGISTER");
        assertTrue(ad.waitLoaded(Duration.ofSeconds(30), "list"), "The Register should load");
        assertTrue(ad.openArtiste(key), name + " should open from the Register");
        assertTrue(ad.block("e2e block " + key), "Block → \"Block artiste\" → Block should make it Blocked");
        List<String> actions = ad.artisteActions();
        System.out.println(">>> blocked: actions " + actions);
        assertEquals(List.of("Unblock"), actions, "A blocked artiste offers only Unblock (no Edit details, Verify or portal link)");
        assertTrue(ad.unblock(), "Unblock (no confirmation) should make it Pending again");
        assertTrue(ad.artisteActions().contains("Block"), "Unblocked: Block is offered again");
        ad.toolbarBack();
        assertTrue(ad.registerLists(key) && ad.registerStatuses().contains("Pending"),
                "The Register row reads Pending again: " + ad.registerStatuses());
        screenshot("ad-block-unblock");
    }

    // ============================== 22 Nov: Rates & Config (web AD-31 … AD-35) ==============================

    /** Puts back the day rate AAD-14 recorded ({@code rateBefore}); true when nothing is left to put back. */
    @SuppressWarnings("unchecked")
    private static boolean restoreRecordedRate(AdDashboardPage ad) {
        Object rec = KitState.read(KIT).get("rateBefore");
        if (!(rec instanceof Map<?, ?>)) return true;
        Map<String, Object> m = (Map<String, Object>) rec;
        String cat = String.valueOf(m.get("category")), was = String.valueOf(m.get("amount"));
        String cur = ad.openDayRate(cat);
        if (cur == null) return false;
        if (sameAmount(cur, was)) {
            ad.tapDialogButton("Cancel");
            clearRecord(KIT, "rateBefore");
            return true;
        }
        if (!ad.setDialogAmount(was.isEmpty() ? "0" : was) || !ad.saveConfig()) return false;
        boolean back = sameAmount(ad.dayRateShown(cat), was);
        System.out.println(">>> " + cat + " put back to " + (was.isEmpty() ? "0" : was) + ": " + (back ? "yes" : "NO") + " (shows "
                + ad.dayRateShown(cat) + ")");
        if (back) clearRecord(KIT, "rateBefore");
        return back;
    }

    @Test
    @Order(14)
    @DisplayName("AAD-14 · Rates & Config → 04 Non-union Rates → \"Independent Film Rates\" (user2): a day rate for all 8 categories; one changed → \"Save changes\" → kept after the reload → put back as recorded")
    void nonUnionDayRates() {
        requireDataChanges("changes one Independent Film Rate, saves it and puts it back as recorded");
        AdDashboardPage ad = row(phone("user2"), "Rates & Config", "RATES & CONFIG");
        assertTrue(ad.waitLoaded(Duration.ofSeconds(30), "statSections"), "Rates & Config should load. Screen: " + ad.describeScreen());
        assertTrue(restoreRecordedRate(ad), "A day rate an earlier run changed couldn't be put back first: " + KitState.read(KIT).get("rateBefore"));
        List<String> cats = ad.dayRateCategories();
        Map<String, String> shown = new LinkedHashMap<>();
        for (String c : AdDashboardPage.CATEGORIES) shown.put(c, ad.dayRateShown(c));
        System.out.println(">>> Independent Film Rates: " + shown);
        List<String> missing = AdDashboardPage.CATEGORIES.stream().filter(c -> !cats.contains(c)).toList();
        assertTrue(missing.isEmpty(), "Categories missing from Independent Film Rates: " + missing + " (rows " + cats + ")");

        String cat = "General SA";
        String before = ad.openDayRate(cat);
        assertNotNull(before, "Tapping \"" + cat + "\" should open its amount dialog (\"" + cat + "\" / Cancel / Set). Screen: "
                + ad.describeScreen());
        double next = amount(before) + 1;
        String target = next == Math.floor(next) ? String.valueOf((long) next) : String.valueOf(next);
        recordOnce(KIT, "rateBefore", Map.of("category", cat, "amount", before, "at", java.time.Instant.now().toString()));
        assertTrue(ad.setDialogAmount(target), "The amount dialog should take " + target + " and close on \"Set\"");
        assertTrue(ad.saveConfig(), "\"Save changes\" should save (\"Rate config saved\") and go off again. Screen: " + ad.describeScreen());
        String after = ad.dayRateShown(cat);
        System.out.println(">>> " + cat + ": " + before + " → " + target + " · after the reload " + after);

        boolean back = restoreRecordedRate(ad);
        String restored = ad.dayRateShown(cat);
        screenshot("ad-rates-day-rate");
        assertTrue(sameAmount(after, target), cat + " should read " + target + " after saving and reloading, shows '" + after + "'");
        assertTrue(back, cat + " should be put back to '" + before + "' (shows '" + restored + "'); the SWEEP retries from " + KIT + " rateBefore");
    }

    @Test
    @Order(15)
    @DisplayName("AAD-15 · Rates & Config → Non-union \"Day Types\" (user2): rows (SWD / CWD / SCWD / custom · WORK · MEAL); \"+ Add day type\" gives WORK and MEAL steppers of 15 min; left unsaved")
    void nonUnionDayTypes() {
        Phone p = phone("user2");
        AdDashboardPage ad = row(p, "Rates & Config", "RATES & CONFIG");
        assertTrue(ad.waitLoaded(Duration.ofSeconds(30), "statSections"), "Rates & Config should load");
        assertTrue(ad.scrollToText("DAY TYPES"), "The \"Day Types\" header (CAPS) expected. Screen: " + ad.describeScreen());
        List<String> rows = ad.dayTypeRows();
        boolean empty = ad.hasText("No day types yet — add SWD / CWD / SCWD or a custom type.", Duration.ofSeconds(1));
        System.out.println(">>> day types: " + (empty ? "none" : rows) + (rows.stream().anyMatch(r -> r.startsWith("SWD ")) ? "" : " (no SWD: the web kit's AD-32 adds it and its sweep removes it)"));
        assertTrue(!rows.isEmpty() || empty, "Day type rows or \"No day types yet …\" expected. Screen: " + ad.describeScreen());
        for (String r : rows) {
            assertTrue(r.matches(".+ · WORK \\d+h \\d{2}m · MEAL \\d+h \\d{2}m"), "A day type row reads type · WORK h m · MEAL h m: " + r);
        }
        String[] steps = ad.tryDayTypeSteppers();
        assertNotNull(steps, "\"+ Add day type\" should add a row with WORK and MEAL −/+ steppers. Screen: " + ad.describeScreen());
        System.out.println(">>> new day type row after one + each: WORK " + steps[0] + " · MEAL " + steps[1] + " (removed, not saved)");
        ad.toolbarBack();
        assertTrue(ad.openRow("Rates & Config", "RATES & CONFIG"), "Rates & Config should open again");
        ad.waitLoaded(Duration.ofSeconds(30), "statSections");
        List<String> again = ad.dayTypeRows();
        assertEquals("0h 15m", steps[0], "WORK moves by 15 minutes");
        assertEquals("0h 15m", steps[1], "MEAL moves by 15 minutes");
        assertEquals(rows, again, "Nothing was saved: the day types are as they were");
    }

    @Test
    @Order(16)
    @DisplayName("AAD-16 · Rates & Config → Non-union \"Allowances & Additional Fees\" (user2): both lists and their \"+ Add\"; a non-union Rentals list is expected too (user, 22 Nov)")
    void nonUnionAllowancesFees() {
        Phone p = phone("user2");
        AdDashboardPage ad = row(p, "Rates & Config", "RATES & CONFIG");
        assertTrue(ad.waitLoaded(Duration.ofSeconds(30), "statSections"), "Rates & Config should load");
        assertTrue(ad.scrollToText("ALLOWANCES & ADDITIONAL FEES"), "The \"Allowances & Additional Fees\" header (CAPS) expected");
        List<String> fees = ad.childTexts("additionalFeesCard");
        List<String> allowances = ad.childTexts("allowancesCard");
        System.out.println(">>> additional fees " + fees + " · allowances " + allowances
                + (fees.contains("e2e fee") || allowances.contains("e2e allowance") ? "" : " (no e2e fee / allowance: the web kit's AD-33 adds them, its sweep removes them)"));
        assertFalse(fees.isEmpty(), "Additional Fees shows its rows or \"None added.\"");
        assertFalse(allowances.isEmpty(), "Allowances shows its rows or \"None added.\"");
        assertTrue(ad.shown("addFeeBtn", Duration.ofSeconds(2)) || ad.scrollToText("ADDITIONAL FEES"), "Additional Fees \"+ Add\" expected");
        assertTrue(ad.shown("addAllowanceBtn", Duration.ofSeconds(2)), "Allowances \"+ Add\" expected");
        ad.scrollToTop();
        List<String> all = ad.screenTextsScrolled(14);
        ad.scrollToTop();
        boolean rentals = all.stream().anyMatch(t -> t.matches("(?i).*\\brentals?\\b.*"));
        screenshot("ad-rates-allowances");
        assertTrue(rentals, "No non-union Rentals list (user, 22 Nov: \"the allowances and rentals for non-unions\"; web AD-33): "
                + "Non-union Rates has Independent Film Rates, Day Types, Non-union Pay Breakdown and Allowances & Additional Fees "
                + "only (RatesConfigActivity.kt:483-484). Fees " + fees + ", allowances " + allowances);
    }

    @Test
    @Order(17)
    @DisplayName("AAD-17 · Rates & Config → \"Non-union Pay Breakdown\" (user2): Overtimes / Premiums / Penalties; \"+ Add\" opens \"Overtime rule\" (Label, Rate type, Amount, Base rate), cancelled unsaved")
    void nonUnionPayRules() {
        Phone p = phone("user2");
        AdDashboardPage ad = row(p, "Rates & Config", "RATES & CONFIG");
        assertTrue(ad.waitLoaded(Duration.ofSeconds(30), "statSections"), "Rates & Config should load");
        List<String> pb = ad.payBreakdownTexts();
        System.out.println(">>> Non-union Pay Breakdown: " + pb);
        for (String g : new String[]{"OVERTIMES", "PREMIUMS", "PENALTIES"}) {
            assertTrue(pb.stream().anyMatch(t -> t.matches(g + " · \\d+")), "Group \"" + g + " · N\" expected: " + pb);
        }
        String otBefore = pb.stream().filter(t -> t.startsWith("OVERTIMES · ")).findFirst().orElse("");
        List<String> dialog = ad.peekOvertimeRuleDialog();
        System.out.println(">>> the Overtimes \"+ Add\" dialog: " + dialog);
        ad.toolbarBack();
        assertTrue(ad.openRow("Rates & Config", "RATES & CONFIG"), "Rates & Config should open again");
        ad.waitLoaded(Duration.ofSeconds(30), "statSections");
        String otAfter = ad.payBreakdownTexts().stream().filter(t -> t.startsWith("OVERTIMES · ")).findFirst().orElse("");
        assertTrue(dialog.contains("Overtime rule"), "\"+ Add\" should open \"Overtime rule\": " + dialog);
        for (String f : new String[]{"LABEL", "RATE TYPE", "AMOUNT", "BASE RATE"}) {
            assertTrue(dialog.stream().anyMatch(t -> t.equalsIgnoreCase(f)), "The rule dialog's \"" + f + "\" field: " + dialog);
        }
        assertEquals(otBefore, otAfter, "Nothing was saved: the overtime count is as it was");
    }

    @Test
    @Order(18)
    @DisplayName("AAD-18 · Rates & Config → 05 \"Union Pay Breakdown\" (user2): the saved unions' \"Day rate per category\" (all 8); \"+ Add Union Pay Breakdown\" → territory → agreement → its rates per category; nothing saved")
    void unionRates() {
        Phone p = phone("user2");
        AdDashboardPage ad = row(p, "Rates & Config", "RATES & CONFIG");
        assertTrue(ad.waitLoaded(Duration.ofSeconds(30), "statSections"), "Rates & Config should load");
        List<String> unions = ad.unionTexts();
        boolean none = unions.stream().anyMatch(t -> t.startsWith("No union agreements saved yet."));
        List<String> labels = unions.stream().filter(t -> !t.matches("(?i)saved|unsaved|✕") && !t.startsWith("No union agreements")).toList();
        System.out.println(">>> Union Pay Breakdown: " + unions);
        List<String> savedRates = List.of();
        if (!none && !labels.isEmpty()) {
            savedRates = ad.openUnionRates(labels.get(0));
            System.out.println(">>> " + labels.get(0) + " — " + savedRates);
        }
        AdDashboardPage.UnionFlow flow = ad.peekUnionAddFlow("United Kingdom");
        System.out.println(">>> add flow: " + flow);
        ad.toolbarBack();
        assertTrue(ad.openRow("Rates & Config", "RATES & CONFIG"), "Rates & Config should open again");
        ad.waitLoaded(Duration.ofSeconds(30), "statSections");
        List<String> after = ad.unionTexts();
        screenshot("ad-rates-union");
        if (!none && !labels.isEmpty()) {
            assertTrue(savedRates.contains("Day rate per category") && savedRates.containsAll(AdDashboardPage.CATEGORIES),
                    "\"" + labels.get(0) + "\" should open \"Day rate per category\" with all 8 categories: " + savedRates);
        }
        assertTrue(flow.territoryPicker(), "\"+ Add Union Pay Breakdown\" should open \"Select territory\"");
        assertEquals("United Kingdom", flow.territory(), "\"Select territory\" should offer United Kingdom");
        assertFalse(flow.agreements().isEmpty(), "\"Select agreement\" should list the United Kingdom's union agreements: " + flow);
        assertTrue(flow.rates().contains("Day rate per category") && flow.rates().containsAll(AdDashboardPage.CATEGORIES),
                "The agreement \"" + flow.agreement() + "\" should open \"Day rate per category\" with all 8 categories: " + flow.rates());
        assertEquals(unions, after, "Nothing was saved: Union Pay Breakdown is as it was");
    }

    // ============================== 22 Nov: tomorrow, Upcoming, a past day ==============================

    @Test
    @Order(19)
    @DisplayName("AAD-19 · The run's artiste on TOMORROW's day (user2): Add Extras → \"Tomorrow\" → Existing artiste → \"Add to the Day’s List\" → \"On this day\" lists them (stays)")
    void bookTomorrow() {
        requireDataChanges("books this run's external artiste on tomorrow's day (it stays: Android has no \"Remove from the list\")");
        String name = extraName();
        assertNotNull(name, "No Android external artiste to book: AAD-12 didn't create one and none is recorded in " + KIT);
        AdDashboardPage ad = row(phone("user2"), "Add Extras", "ADD EXTRAS");
        ad.addExtrasLock();
        assertTrue(ad.tapId("dayTomorrow"), "\"Tomorrow\" should be selectable");
        String lock = ad.addExtrasLock();
        String label = ad.textOf("dayLabel");
        System.out.println(">>> " + label + " · lock '" + lock + "' · on this day " + ad.texts("tName"));
        assertTrue(label.startsWith("Tomorrow · "), "Tomorrow should be selected: " + label);
        assertEquals("", lock, "Add Extras should be open on tomorrow");
        boolean already = ad.dayListHas(name);
        if (!already) {
            assertTrue(ad.bookExisting(name), "\"Existing artiste\" → " + name + " → \"Add to the Day’s List\" should put them on tomorrow's "
                    + "list (\"Added to the day's list\"). Screen: " + ad.describeScreen());
        } else {
            System.out.println(">>> " + name + " is already on tomorrow's list (an earlier run today)");
        }
        KitState.patch(KIT, Map.of("tomorrowBooked", Map.of("date", tomorrow().toString(), "name", name)));
        screenshot("ad-tomorrow-booked");
    }

    private ScheduleCard upcomingTomorrow(AdDashboardPage ad, List<ScheduleCard> cards) {
        String date = cardDate(tomorrow());
        ScheduleCard t = cards.stream().filter(c -> "UPCOMING".equals(c.section()) && date.equals(c.date())).findFirst().orElse(null);
        if (t == null) {
            // The list may predate AAD-19's booking: pull to refresh once and read again (24 Nov: no UPCOMING after the booking).
            ad.scrollToTop();
            ad.swipeDown();
            ad.waitLoaded(Duration.ofSeconds(20), "list");
            List<ScheduleCard> again = ad.scheduleCards();
            cards.clear();
            cards.addAll(again);
            t = again.stream().filter(c -> "UPCOMING".equals(c.section()) && date.equals(c.date())).findFirst().orElse(null);
        }
        return t;
    }

    private AdDashboardPage openTomorrow(Phone p) {
        AdDashboardPage ad = row(p, "Shoot Schedule", "SHOOT SCHEDULE");
        List<ScheduleCard> cards = ad.scheduleCards();
        ScheduleCard t = upcomingTomorrow(ad, cards);
        assertNotNull(t, "Tomorrow (" + cardDate(tomorrow()) + ") should be under UPCOMING (AAD-19 / the web kit's AD-41 book it): " + cards);
        assertTrue(ad.openScheduleCard(t.sd(), t.date()), "Tapping " + t + " should open the \"SHOOT DAY\" runner. Screen: " + ad.describeScreen());
        assertEquals("SHOOT DAY", ad.toolbarTitle(), "Another day than today opens the runner titled \"SHOOT DAY\"");
        ad.waitLoaded(Duration.ofSeconds(30), "runTitle");
        return ad;
    }

    @Test
    @Order(20)
    @DisplayName("AAD-20 · Shoot Schedule (user2): UPCOMING lists tomorrow; opened, it reads \"Read only — this shoot day is in the future.\" with no Submit (web AD-50)")
    void upcomingReadOnly() {
        Phone p = phone("user2");
        AdDashboardPage ad = row(p, "Shoot Schedule", "SHOOT SCHEDULE");
        List<ScheduleCard> cards = ad.scheduleCards();
        System.out.println(">>> schedule: " + cards);
        ScheduleCard t = upcomingTomorrow(ad, cards);
        assertNotNull(t, "Tomorrow (" + cardDate(tomorrow()) + ") should be under UPCOMING: " + cards);
        assertTrue(ad.openScheduleCard(t.sd(), t.date()), "Tapping " + t + " should open it. Screen: " + ad.describeScreen());
        ad.waitLoaded(Duration.ofSeconds(30), "runTitle");
        String title = ad.toolbarTitle() + " · " + ad.textOf("runTitle") + " · " + ad.textOf("runSub");
        boolean readOnlyText = ad.hasTextContaining("Read only — this shoot day is in the future", Duration.ofSeconds(3));
        String addl = ad.runnerAdditionalsButton();
        ad.runnerPhase(1);
        List<String> names = ad.runnerNames("aName");
        String marks = names.isEmpty() ? "no rows" : names.get(0) + " " + ad.attendanceStatus(names.get(0)) + " " + ad.attendanceActions(names.get(0));
        ad.runnerPhase(4);
        boolean submitOffered = ad.scrollToText("Go to Submit Day  →") && ad.tapId("goToSubmitBtn")
                && ad.waitToolbarTitle("SUBMIT DAY", Duration.ofSeconds(15));
        String banner = submitOffered ? ad.submitBanner() : "";
        if (submitOffered) ad.toolbarBack();
        String seen = title + " | Additionals button \"" + addl + "\" | attendance: " + marks + " | Submit Day: "
                + (submitOffered ? "\"" + banner + "\"" : "not offered");
        System.out.println(">>> tomorrow opened: " + seen);
        screenshot("ad-upcoming");
        assertTrue(readOnlyText, "A future day should read \"Read only — this shoot day is in the future.\" (web AD-50; user, 22 Nov: the AD "
                + "works only current and past days). Android has no such state — the runner locks only submitted / approved / "
                + "published days or a user without Posting (LiveDayActivity.kt:422). Seen: " + seen);
        assertFalse(submitOffered && !banner.startsWith("Read only."), "A future day must offer no Submit. Seen: " + seen);
    }

    @Test
    @Order(21)
    @DisplayName("AAD-21 · Attendance on tomorrow (user2, SHOOT DAY runner): the run's artiste \"Mark absent\" → Absent → \"Undo\" → Not marked → \"Time ▾\" 07:30 → Present → Wrap \"Time ▾\" 17:30; nobody is left present without an out time; the web kit's tomorrow artistes stay unmarked")
    void attendanceTomorrow() {
        requireDataChanges("marks the run's artiste on tomorrow's day (absent → undo → present at 07:30) and wraps them at 17:30");
        String name = extraName();
        assertNotNull(name, "No Android external artiste: AAD-12 didn't create one and none is recorded in " + KIT);
        AdDashboardPage ad = openTomorrow(phone("user2"));
        ad.runnerPhase(1);
        assertTrue(ad.hasText("MARK ARRIVALS", Duration.ofSeconds(5)) || ad.hasText("Mark arrivals", Duration.ofSeconds(1)),
                "The Attendance section \"Mark arrivals\". Screen: " + ad.describeScreen());
        List<String> names = ad.runnerNames("aName");
        System.out.println(">>> tomorrow's artistes: " + names + " · pill " + ad.textOf("arrivalsPill"));
        assertTrue(names.contains(name), name + " should be on tomorrow's day (AAD-19): " + names);
        String was = ad.attendanceStatus(name);
        if ("Present".equals(was) || "Absent".equals(was)) {
            System.out.println(">>> " + name + " was " + was + " (an earlier run) — undone first");
            assertTrue(ad.undoMark(name), "Undo should take " + name + " back to Not marked. Actions: " + ad.attendanceActions(name));
        }
        List<String> fresh = ad.attendanceActions(name);
        assertTrue(fresh.containsAll(List.of("Mark present", "Time ▾", "Mark absent")),
                "A not-marked row offers Mark present / Time ▾ / Mark absent: " + fresh);
        assertTrue(ad.markAbsent(name), "\"Mark absent\" → Absent. Row: " + ad.attendanceActions(name));
        List<String> absent = ad.attendanceActions(name);
        assertTrue(absent.contains("Undo") && absent.contains("Absent"), "An absent row shows \"Absent\" + \"Undo\": " + absent);
        assertTrue(ad.undoMark(name), "\"Undo\" → Not marked. Row: " + ad.attendanceActions(name));
        assertTrue(ad.callInAt(name, 7, 30), "\"Time ▾\" 07:30 → Present. Row: " + ad.attendanceActions(name));
        List<String> present = ad.attendanceActions(name);
        assertTrue(present.stream().anyMatch(a -> a.startsWith("07:30")), "The Arrived time reads 07:30: " + present);

        // Wrap out (coordinator, 22 Nov): when tomorrow becomes today the web kit submits it, and the server refuses a day with
        // a present artiste still unwrapped. The web kit leaves its own tomorrow booking (AD-41) unmarked, so only the kit's own
        // artistes are marked and wrapped here: this run's, and any "e2e Android Extra …" an earlier AAD-21 left present.
        ad.runnerPhase(3);
        List<String> wrapped = new ArrayList<>(), unwrappable = new ArrayList<>();
        for (String n : ad.runnerNames("wName")) {
            if (!"Set out".equals(ad.wrapOut(n))) continue;
            if (!n.equals(name) && !n.startsWith("e2e Android Extra ")) continue;
            if (ad.wrapAt(n, 17, 30)) wrapped.add(n);
            else unwrappable.add(n + " (out button \"" + ad.wrapOut(n) + "\")");
        }
        String wp = ad.wrapPill();
        List<String> stillOpen = ad.runnerNames("wName").stream().filter(n -> "Set out".equals(ad.wrapOut(n))).toList();
        String ourOut = ad.wrapOut(name);
        List<String> others = stillOpen.stream().filter(n -> !n.equals(name) && !n.startsWith("e2e Android Extra ")).toList();
        System.out.println(">>> wrapped at 17:30: " + wrapped + " · " + name + " out " + ourOut + " · wrap pill " + wp
                + " · still without an out time " + stillOpen);
        KitState.patch(KIT, Map.of("tomorrowMarked", Map.of("date", tomorrow().toString(), "name", name, "wrapped", wrapped)));
        screenshot("ad-tomorrow-attendance");
        assertTrue(unwrappable.isEmpty(), "Wrap \"Time ▾\" 17:30 couldn't set an out time for " + unwrappable + ". Screen: " + ad.describeScreen());
        assertTrue(ourOut.matches("\\d{1,2}:\\d{2}.*"), name + " should have an out time after Wrap \"Time ▾\" 17:30, shows \"" + ourOut + "\"");
        assertTrue(stillOpen.isEmpty(), "No present artiste may be left without an out time on tomorrow's day (the web kit submits it "
                + "once it is today; the server refuses \"Not wrapped yet\"): " + stillOpen
                + (others.isEmpty() ? "" : " — " + others + " were marked present by someone else and are not wrapped here") + ". Wrap " + wp);
    }

    @Test
    @Order(22)
    @DisplayName("AAD-22 · Additionals on tomorrow (user2, SHOOT DAY → Additionals): an artiste's allowance / additional-fee tile from their rates turned on (saved at once) and off again; \"Allow.\" back as it was")
    void additionalsTomorrow() {
        requireDataChanges("toggles an allowance / additional-fee tile on tomorrow's day and back");
        AdDashboardPage ad = openTomorrow(phone("user2"));
        assertTrue(ad.openAdditionalsFromRunner(), "\"Open Additionals  →\" should open ADDITIONALS for tomorrow. Screen: " + ad.describeScreen());
        String strip = ad.textOf("dayStrip"), banner = ad.textOf("infoBanner");
        System.out.println(">>> " + strip + " · " + banner);
        assertTrue(strip.startsWith("Shoot day · "), "The strip names the opened day (\"Shoot day · <date>\"): " + strip);
        assertTrue(banner.startsWith("Tap an artiste to toggle"), "Tomorrow is editable (\"Tap an artiste to toggle …\"): " + banner);
        List<String> names = new ArrayList<>(ad.textsScrolled("tName", 4));
        String mine = extraName();
        if (mine != null && names.remove(mine)) names.add(0, mine);
        List<String> seen = new ArrayList<>();
        String used = null, tile = null, checkBefore = null, on = null, off = null, lineBefore = null;
        for (String n : names) {
            String line = ad.additionalsLine(n);
            if (!ad.openAdditionalsSheet(n)) {
                seen.add(n + ": the sheet didn't open");
                continue;
            }
            List<String[]> tiles = ad.additionalTiles();
            seen.add(n + ": " + (tiles.isEmpty()
                    ? (ad.hasTextContaining("No allowances or additional fees in this artiste", Duration.ofSeconds(1)) ? "none in their deal" : "no tiles")
                    : tiles.stream().map(x -> x[0] + " " + x[2] + ("✓".equals(x[1]) ? " ✓" : "")).toList().toString()));
            String[] pick = tiles.stream().filter(x -> x[0].equalsIgnoreCase("e2e allowance") || x[0].equalsIgnoreCase("e2e fee"))
                    .findFirst().orElse(tiles.isEmpty() ? null : tiles.get(0));
            if (pick == null) {
                ad.closeAdditionalsSheet();
                continue;
            }
            used = n;
            tile = pick[0];
            checkBefore = pick[1];
            lineBefore = line;
            on = ad.toggleTile(tile);
            off = ad.toggleTile(tile);
            ad.closeAdditionalsSheet();
            break;
        }
        System.out.println(">>> tiles: " + seen);
        assertNotNull(used, "No artiste on tomorrow's day has an allowance / additional-fee tile from their rates (web AD-44 expects "
                + "\"e2e allowance\" / \"e2e fee\", which the web kit's AD-33 adds and its sweep removes). Seen: " + seen);
        String lineAfter = ad.additionalsLine(used);
        assertTrue(ad.openAdditionalsSheet(used), "The sheet of " + used + " should open again");
        String finalTile = tile;
        String checkAgain = ad.additionalTiles().stream().filter(x -> x[0].equals(finalTile)).findFirst().map(x -> x[1]).orElse(null);
        ad.closeAdditionalsSheet();
        System.out.println(">>> " + used + " · \"" + tile + "\": " + (checkBefore.isEmpty() ? "off" : "on") + " → " + on + " → " + off
                + " · after reopening '" + checkAgain + "' · line " + lineBefore + " → " + lineAfter);
        screenshot("ad-tomorrow-additionals");
        assertNotNull(on, "Tapping \"" + tile + "\" should flip its tick");
        assertNotEquals(checkBefore, on, "The first tap flips \"" + tile + "\" (saved at once: \"" + used + " — additionals updated\")");
        assertEquals(checkBefore, off, "The second tap puts \"" + tile + "\" back");
        assertEquals(checkBefore, checkAgain, "Reopened, \"" + tile + "\" reads as it was (the server holds the put-back state)");
        assertEquals(lineBefore, lineAfter, "The row's \"Pay · Allow.\" line is back as it was");
    }

    @Test
    @Order(23)
    @DisplayName("AAD-23 · A past day nobody submitted (user2): Shoot Schedule → PAST → the newest open day → SHOOT DAY → everyone called in 07:30 and wrapped 17:30 → Submit Day → typed name → \"Submit Day & Post PO\" → \"Day N submitted\"; its agency POs recorded; the card reads Submitted")
    void submitPastDay() {
        requireDataChanges("submits the newest past day nobody submitted (can't be undone; may raise the agency's PENDING PO, recorded for the web sweep)");
        Phone p = phone("user2");
        AdDashboardPage ad = row(p, "Shoot Schedule", "SHOOT SCHEDULE");
        List<ScheduleCard> cards = ad.scheduleCards();
        List<ScheduleCard> past = cards.stream().filter(c -> "PAST".equals(c.section())).toList();
        List<ScheduleCard> open = past.stream().filter(c -> "In progress".equals(c.status()) && c.po().isEmpty() && c.saCount() > 0).toList();
        System.out.println(">>> PAST: " + past);
        assertFalse(open.isEmpty(), "No unsubmitted day with artistes under PAST (decision, 22 Nov: fail when there is none — a day booked for "
                + "tomorrow that no run submits becomes one). PAST: " + past);

        ScheduleCard day = null;
        List<String> lockedDays = new ArrayList<>();
        for (ScheduleCard c : open) {
            assertTrue(ad.openScheduleCard(c.sd(), c.date()), "Tapping " + c + " should open the SHOOT DAY runner. Screen: " + ad.describeScreen());
            ad.waitLoaded(Duration.ofSeconds(30), "runTitle");
            String addl = ad.runnerAdditionalsButton();
            if (addl.startsWith("View Additionals")) {
                lockedDays.add(c.key() + " (\"" + addl + "\": read-only, e.g. approved)");
                ad.toolbarBack();
                ad.waitLoaded(Duration.ofSeconds(30), "tSection", "tTitle");
                continue;
            }
            day = c;
            break;
        }
        assertNotNull(day, "Every open-looking day under PAST opens read-only: " + lockedDays);
        ad.scrollToTop();
        String runTitle = ad.textOf("runTitle") + " · " + ad.textOf("runSub");
        System.out.println(">>> submitting " + day + " · " + runTitle + (lockedDays.isEmpty() ? "" : " · skipped " + lockedDays));

        ad.runnerPhase(1);
        List<String> calledIn = new ArrayList<>();
        for (String n : ad.runnerNames("aName")) {
            if ("Not marked".equals(ad.attendanceStatus(n))) {
                assertTrue(ad.callInAt(n, 7, 30), "\"Time ▾\" 07:30 should mark " + n + " present on " + day.key() + ". Row: " + ad.attendanceActions(n));
                calledIn.add(n);
            }
        }
        ad.runnerPhase(3);
        List<String> wrapped = new ArrayList<>();
        for (String n : ad.runnerNames("wName")) {
            if ("Set out".equals(ad.wrapOut(n))) {
                assertTrue(ad.wrapAt(n, 17, 30), "\"Time ▾\" 17:30 should wrap " + n + " on " + day.key() + ". Screen: " + ad.describeScreen());
                wrapped.add(n);
            }
        }
        String wp = ad.wrapPill();
        System.out.println(">>> called in " + calledIn + " · wrapped " + wrapped + " · wrap pill " + wp);
        String[] w = wp.split("/");
        assertTrue(w.length == 2 && w[0].trim().equals(w[1].trim()) && !w[1].trim().equals("0"),
                "Every present artiste must be wrapped before submitting (the server refuses after making the POs): wrap " + wp);

        // 25 Nov 12:08 (first run that reached here): with every row wrapped the runner stays on "Wrap · In progress" and the
        // "4 Additionals" cell doesn't move on; the bottom "Wrap done — Additionals →" closes Wrap and opens Additionals.
        if (ad.scrollToTextMatching("Wrap done.*Additionals.*")) {
            assertTrue(ad.tapTextMatching("Wrap done.*Additionals.*"), "\"Wrap done — Additionals →\" should be tappable");
            try {
                Thread.sleep(1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        ad.runnerPhase(4);
        // 13:37: then Additionals reads "In progress" with "Open Additionals  →" and "Additionals done — Submit  →"; the
        // latter closes Additionals and moves the runner on to Submit ("Go to Submit Day  →"), or opens SUBMIT DAY itself.
        if (ad.scrollToTextMatching("Additionals done.*Submit.*")) {
            assertTrue(ad.tapTextMatching("Additionals done.*Submit.*"), "\"Additionals done — Submit  →\" should be tappable");
            try {
                Thread.sleep(1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        boolean onSubmit = ad.waitToolbarTitle("SUBMIT DAY", Duration.ofSeconds(3));
        if (!onSubmit) {
            if (!ad.scrollToText("Go to Submit Day  →")) ad.runnerPhase(5);
            onSubmit = ad.scrollToText("Go to Submit Day  →") && ad.tapId("goToSubmitBtn") && ad.waitToolbarTitle("SUBMIT DAY", Duration.ofSeconds(15));
        }
        assertTrue(onSubmit, "\"Additionals done — Submit  →\" / \"Go to Submit Day  →\" should open SUBMIT DAY for " + day.key()
                + ". Screen: " + ad.describeScreen());
        String banner = ad.submitBanner();
        List<String> summary = ad.summaryRows().stream().map(r -> String.join(" | ", r)).toList();
        ad.scrollToTop();
        List<String> pageBefore = ad.submitPageTexts();
        System.out.println(">>> before: \"" + banner + "\" · " + summary + " · " + pageBefore);
        assertFalse(banner.startsWith("Not ready.") || banner.startsWith("Read only."), day.key() + " isn't ready to submit: \"" + banner + "\"");
        // 26 Nov: signOff scrolls with swipes that never start on the sign-off pad (25 Nov 14:07 the UiScrollable swipe drew on
        // the pad, "Type name" never came on screen and Submit stayed out of view); it draws on the pad if typing doesn't take.
        String signed = ad.signOff(p.who().name());
        System.out.println(">>> AD sign-off: " + signed);
        ad.scrollToTop();
        String ready = ad.textOf("sdBanner");
        assertTrue(ad.submitEnabled(), "\"Submit Day & Post PO\" should be on after the typed name. Banner: \"" + ready + "\""
                + (ad.textOf("sdEmpty").isEmpty() ? "" : " · \"" + ad.textOf("sdEmpty") + "\"") + ". Screen: " + ad.describeScreen());
        boolean done = ad.submitDayNow();
        ad.scrollToTop();
        String bannerAfter = ad.textOf("sdBanner");
        List<String> pageAfter = ad.submitPageTexts();
        LinkedHashSet<String> refs = new LinkedHashSet<>();
        for (String t : pageAfter) {
            Matcher m = AGENCY_PO_REF.matcher(t);
            while (m.find()) refs.add(m.group());
        }
        boolean agencyCards = pageAfter.stream().anyMatch(t -> t.startsWith("Purchase Order — "));
        if (agencyCards && !refs.isEmpty()) {
            // For the web sweep (user, 22 Nov): it deletes the kit's agency POs in Account Hub → Purchase Orders.
            for (String r : refs) append("adPOs", r);
        }
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("day", day.key());
        rec.put("submitted", done);
        rec.put("banner", bannerAfter);
        rec.put("poRefs", new ArrayList<>(refs));
        rec.put("at", java.time.Instant.now().toString());
        append("pastSubmitted", rec);
        System.out.println(">>> after: \"" + bannerAfter + "\" · agency PO refs " + refs + " · signed " + ad.textOf("signedMeta"));
        screenshot("ad-past-submitted");

        ad.toolbarBack();
        ad.toolbarBack();
        ScheduleCard again = null;
        if (ad.waitToolbarTitle("SHOOT SCHEDULE", Duration.ofSeconds(10))) {
            for (ScheduleCard c : ad.scheduleCards()) if (c.key().equals(day.key())) again = c;
        }
        System.out.println(">>> the card now: " + again);
        assertTrue(done, "\"Submit Day & Post PO\" should submit " + day.key() + " (\"Day N submitted · …\"). Banner: \"" + bannerAfter
                + "\". Screen: " + ad.describeScreen());
        assertTrue(again != null && "Submitted".equals(again.status()), "The card should read Submitted: " + again);
    }

    // ============================== 22 Nov: the CSV agency list (web AD-39) ==============================

    /** Keeps a record of every CSV row these runs imported ({@code csvRows}); they stay: Android can't delete artistes. */
    @SuppressWarnings("unchecked")
    private static void recordCsv(Map<String, Object> row) {
        Object cur = KitState.read(KIT).get("csvRows");
        List<Object> list = cur instanceof List<?> l ? new ArrayList<>((List<Object>) l) : new ArrayList<>();
        list.add(row);
        KitState.patch(KIT, Map.of("csvRows", list));
    }

    @Test
    @Order(24)
    @DisplayName("AAD-24 · The CSV agency list (user2, web AD-39): Artistes Onboarding → Upload → \"Choose file\" → AGENCY UPLOAD → a CSV of this run's \"e2e Agency\" artiste → 1 valid → \"Import 1 valid\" → in the Register (Pending) and on today's list (kept: the web kit marks, wraps and submits it with the day); a submitted today says so; a Direct PAYE list is expected too")
    void csvAgencyList() {
        requireDataChanges("imports this run's CSV artiste into the Register and onto today's list (it stays: Android can't delete artistes)");
        // User, 22 Nov: "Add artistes, by manually, by CSV (agencies artistes and direct paye)"; decision (22 Nov, "Write it,
        // keep the rows"): ONE row per run, kept in the Register and on today's list. The web kit then marks it present with
        // everyone else (AD-43 "Mark all present"), wraps it out (AD-13 "Mark all out") and submits it with the day; its
        // agency line goes on the kit agency's PO, which the web sweep deletes in Account Hub → Purchase Orders.
        assertNotNull(KitState.read(WEB_KIT).get("agency"), "The web kit's agency \"" + KIT_AGENCY + "\" isn't registered (web AD-36 registers it "
                + "and keeps it; ~/Downloads/zillit-e2e/" + WEB_KIT + "/kit-state.json has no \"agency\"): the CSV's agency would match nothing");
        Phone p = phone("user2");
        AdDashboardPage sd = row(p, "Submit Day", "SUBMIT DAY");
        String banner = sd.submitBanner();
        // "Day N submitted · dd MMM, HH:mm. N artistes posted to the PO queue." (SubmitDayActivity.kt rerenderBanner)
        boolean submitted = banner.contains("posted to the PO queue") || webSubmittedToday();
        System.out.println(">>> today " + today() + ": Submit Day \"" + banner + "\" · submitted: " + submitted);

        String stamp = DateTimeFormatter.ofPattern("yyyyMMddHHmm").format(LocalDateTime.now(ZoneOffset.UTC));
        String last = "AndCsv" + stamp;
        String name = "e2e " + last;
        String email = "e2e-andcsv-" + stamp + "@example.com";
        String category = "General SA";
        String file = "e2e-android-agency-list-" + stamp + ".csv";
        java.nio.file.Path csv = java.nio.file.Paths.get("build", "ad-csv", file);
        try {
            java.nio.file.Files.createDirectories(csv.getParent());
            // The headers the server maps (artiste-import.js FIELD_SYNONYMS), as the web kit's AD-39 writes them.
            java.nio.file.Files.writeString(csv, "first name,last name,email,agency,category,dob\n"
                    + "e2e," + last + "," + email + "," + KIT_AGENCY + "," + category + ",1990-02-03\n");
        } catch (java.io.IOException e) {
            throw new AssertionError("Couldn't write the CSV " + csv + ": " + e.getMessage(), e);
        }
        String pushed = com.zillit.automation.pages.TalentDealsPage.pushToDownloads(p.udid, csv, file);
        System.out.println(">>> pushed " + file + " to /sdcard/Download: " + pushed.trim());

        AdDashboardPage ad = row(p, "Artistes Onboarding", "ARTISTES ONBOARDING");
        boolean directChoice = ad.screenShows("(?i).*direct\\s*paye.*");
        assertTrue(ad.openAgencyUpload(), "Upload → \"Choose file\" should open AGENCY UPLOAD. Screen: " + ad.describeScreen());
        directChoice |= ad.screenShows("(?i).*direct\\s*paye.*");
        if (submitted) {
            // The web replaces its "today" import with "Today's day is submitted — extras can only be added to the register."
            // (ah_ad_today_submitted_register_only). Android's Agency Upload has no such check: its import always goes to
            // POST /import/commit-today, and the server adds the row to the day whatever its status — so a submitted day
            // would get an unsubmitted row. Nothing is imported unless the screen says so.
            boolean notice = ad.screenShows("(?i).*(day is submitted|only be added to the register).*");
            String seen = ad.describeScreen();
            screenshot("ad-csv-today-submitted");
            System.out.println(">>> today is submitted · Agency Upload says so: " + (notice ? "yes" : "NO") + " · " + seen);
            assertTrue(notice, "Today's day is submitted (Submit Day: \"" + banner + "\"), so Agency Upload should say so and add to the "
                    + "register only, as the web does (\"Today's day is submitted — extras can only be added to the register.\"). It says "
                    + "nothing, and its import would still put the row on today's submitted day (POST /import/commit-today; the server "
                    + "doesn't check the day), so nothing was imported. Screen: " + seen);
        }
        assertEquals("", ad.pickSpreadsheet(file), "The CSV should be picked in the system picker");
        AdDashboardPage.ImportPreview pv = ad.waitPreview(Duration.ofSeconds(90));
        System.out.println(">>> preview: " + pv);
        assertNotNull(pv, "Upload → /import/preview should show Total / Valid / Invalid (or an error) within 90 s. Screen: " + ad.describeScreen());
        assertEquals("", pv.error(), "The preview failed");
        screenshot("ad-csv-preview");
        assertEquals("1", pv.total(), "Total: the CSV has 1 row. " + pv);
        assertEquals("1", pv.valid(), "Valid: the row has a first and last name and a good email. " + pv);
        assertEquals("0", pv.invalid(), "Invalid. " + pv);
        assertTrue(pv.names().contains(name), "The row should read " + name + ": " + pv.names());
        assertTrue(pv.subs().stream().anyMatch(s -> s.contains(KIT_AGENCY)),
                "The row's line should carry the agency \"" + KIT_AGENCY + "\" (category · agency): " + pv.subs());
        assertEquals("Import 1 valid", pv.importLabel(), "The import button");

        // From the tap on, the artiste may exist: recorded first (it stays).
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("name", name);
        rec.put("email", email);
        rec.put("agency", KIT_AGENCY);
        rec.put("category", category);
        rec.put("date", today().toString());
        rec.put("todaySubmitted", submitted);
        rec.put("at", java.time.Instant.now().toString());
        recordCsv(rec);
        assertTrue(ad.importValid(Duration.ofSeconds(60)),
                "\"Import 1 valid\" should commit and close Agency Upload (toast \"Imported 1 · added 1 to today\"). Screen: " + ad.describeScreen());

        ad = row(p, "Artiste Register", "ARTISTE REGISTER");
        ad.waitLoaded(Duration.ofSeconds(30), "list");
        assertTrue(ad.registerLists(last), "The Register should list " + name);
        assertTrue(ad.registerStatuses().contains("Pending"), name + " should be Pending (commit-today): " + ad.registerStatuses());
        screenshot("ad-csv-register");

        ad = row(p, "Today's List", "TODAY'S LIST");
        ad.waitLoaded(Duration.ofSeconds(30), "list", "tName");
        ad.typeIn("search", last);
        ad.waitLoaded(Duration.ofSeconds(5), "tName");
        List<String> onToday = ad.todayNames();
        System.out.println(">>> today's list for " + last + ": " + onToday);
        screenshot("ad-csv-today");
        if (submitted) {
            assertFalse(onToday.contains(name), "Today is submitted: " + name + " should be in the register only, not on today's list: " + onToday);
        } else {
            assertTrue(onToday.contains(name), name + " should be on today's list (Android books every imported row on today): " + onToday);
        }

        List<Object> seenWeb = web("ad-dashboard", "AAD-24 web Register", WebSteps.from("./ad-dashboard.mjs", "registerRows", List.of(name)));
        System.out.println(">>> the web Register: " + seenWeb);
        assertTrue(String.valueOf(seenWeb).contains("listed=true"), "The web Register (A) should list " + name + ": " + seenWeb);

        // To the user's rule, like web AD-39 (the server saves every row as an agency artiste).
        assertTrue(directChoice, "No way to import a Direct PAYE list on Android (user, 22 Nov: \"by CSV (agencies artistes and direct paye)\"): "
                + "Agency Upload imports every row as an agency artiste (server artiste-import.js rowToPayload engagement_type 'agency')");
    }
    @Test
    @Order(99)
    @DisplayName("SWEEP · The AAD-14 day rate if a run left it changed (phone); on the web, user1's and user2's AD Dashboard rights put back as SEED found them")
    void sweep() {
        requireDataChanges("puts the AD Dashboard rights (web) and any recorded day rate (phone) back");
        Object rate = KitState.read(KIT).get("rateBefore");
        if (rate != null) {
            AdDashboardPage ad = row(phone("user2"), "Rates & Config", "RATES & CONFIG");
            ad.waitLoaded(Duration.ofSeconds(30), "statSections");
            assertTrue(restoreRecordedRate(ad), "The day rate AAD-14 changed should be put back: " + rate);
        }
        Object pos = KitState.read(KIT).get("adPOs");
        if (pos != null) {
            System.out.println(">>> agency POs Android's past-day submits raised, for the web sweep to delete (Account Hub → Purchase Orders): " + pos);
        }
        Object rec = KitState.read(KIT).get("rights");
        if (rec == null) {
            System.out.println(">>> SWEEP: no rights recorded to put back");
            return;
        }
        web("ad-dashboard", "SWEEP", WebSteps.from("./rights.mjs", "restore", rec));
        clearRecord(KIT, "rights");
    }

    /** Keeps a record of every artiste these runs leave in the Register (Android can't delete them). */
    @SuppressWarnings("unchecked")
    private static void record(String name, String email) {
        Object cur = KitState.read(KIT).get("externalArtistes");
        List<Object> list = cur instanceof List<?> l ? new ArrayList<>((List<Object>) l) : new ArrayList<>();
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("name", name);
        e.put("email", email);
        e.put("created", java.time.Instant.now().toString());
        list.add(e);
        KitState.patch(KIT, Map.of("externalArtistes", list));
    }
}
