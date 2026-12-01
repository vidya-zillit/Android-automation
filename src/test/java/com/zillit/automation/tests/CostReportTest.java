package com.zillit.automation.tests;

import com.zillit.automation.core.KitState;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.core.WebSteps;
import com.zillit.automation.pages.ToolsPage;
import com.zillit.automation.pages.CostReportPage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Locale;

import static com.zillit.automation.core.WebSteps.step;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tools → COST REPORT — mirrors the web kit (zillit_web/e2e/cost-report) and the
 * iOS kit (ios-e2e/cost-report) for what the Android app has.
 *
 * <p>Android Cost Report is READ-ONLY for every role (same as iOS): Current CR
 * (filters, week-to-date date, a rotated WebView table, Fullscreen) and Posted
 * CRs (list → a post's page → the table viewer). The accountant worksheet (Save
 * Version, Publish, Overages, Export, Lock), Trial Balance and Bible Report are
 * NOT on Android, and neither are search, an account's entries or a post's Export
 * — so CR-10…15, CR-20, CR-21, CR-30, CR-31 and CR-22's export have no Android
 * case. Nothing here writes data (opening a post only clears its unread badge).
 *
 * <p>Role (one device): user1 = any user with the Cost Report tool's Viewing (the
 * app does no role check). The post to look for is the newest one the web Cost
 * Report kit published ({@code ~/Downloads/zillit-e2e/cost-report/kit-state.json →
 * lastSnapshotUrl}); its id is matched against the post page's "Snapshot id".
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CostReportTest extends RoleSuiteTest {

    @Override
    protected List<Slot> slots() {
        return List.of(new Slot("user1", "Cost Report viewer: any user with the Cost Report tool's Viewing"));
    }

    private CostReportPage open() {
        Phone p = phone("user1");
        openTool(p, CostReportPage.TOOL_NAMES);
        CostReportPage cr = new CostReportPage(p.driver);
        assertTrue(cr.isOpen(Duration.ofSeconds(20)), "Cost Report should open with its tabs. Screen: " + cr.describeScreen());
        return cr;
    }

    private CostReportPage openLive() {
        CostReportPage cr = open();
        cr.openTab("Current CR");
        assertTrue(cr.waitLiveLoaded(Duration.ofSeconds(90)),
                "Current CR should finish loading (week-to-date bar or an error). Screen: " + cr.describeScreen());
        return cr;
    }

    @Test
    @Order(0)
    @DisplayName("SEED · On the web: user1 gets the Cost Report tool's Viewing (kept, as on iOS)")
    void seed() {
        requireDataChanges("gives user1 Cost Report Viewing on the web");
        web("cost-report", "SEED", step("ensureViewing", person("user1")));
        seeded = true;
    }

    @Test
    @Order(1)
    @DisplayName("ACR-01 · Opens on two tabs, \"Current CR\" and \"Posted CRs\"; no accountant worksheet items")
    void tabsAndNoWorksheet() {
        CostReportPage cr = open();
        List<String> tabs = cr.tabTitles();
        System.out.println(">>> Cost Report tabs: " + tabs);
        assertTrue(tabs.stream().anyMatch(t -> t.equalsIgnoreCase("Current CR")), "\"Current CR\" tab expected, got " + tabs);
        assertTrue(tabs.stream().anyMatch(t -> t.equalsIgnoreCase("Posted CRs")), "\"Posted CRs\" tab expected, got " + tabs);
        List<String> texts = cr.screenTexts();
        List<String> worksheet = CostReportPage.ACCOUNTANT_ITEMS.stream().filter(texts::contains).toList();
        assertTrue(worksheet.isEmpty(), "Android Cost Report is read-only: no worksheet items expected, found " + worksheet);
        screenshot("cost-report-tabs");
    }

    @Test
    @Order(2)
    @DisplayName("ACR-02 · Current CR: COMPANY / BUDGET / CURRENCY filters, WEEK TO DATE UP TO today, the table and Fullscreen — or the unavailable message")
    void currentCr() {
        CostReportPage cr = openLive();
        String err = cr.liveError();
        if (!err.isEmpty()) {
            System.out.println(">>> Current CR error: \"" + err + "\" (no chart of accounts / budget, or a failed load)");
            assertFalse(cr.liveTableShown(), "With an error the table should not show");
            return;
        }
        assertTrue(cr.filtersShown(), "The three filters should show. Screen: " + cr.describeScreen());
        System.out.println(">>> filters: company='" + cr.spinnerValue("spCompany") + "' budget='"
                + cr.spinnerValue("spBudget") + "' currency='" + cr.spinnerValue("spCurrency") + "'");
        assertTrue(cr.wtdBarShown(), "\"WEEK TO DATE UP TO\" should show once loaded");
        String today = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK).format(LocalDate.now());
        assertEquals(today, cr.wtdDate(), "The week-to-date date should default to today");
        assertTrue(cr.liveTableShown(), "The report table (WebView) should show");
        assertTrue(cr.hasText("⛶ Fullscreen") || cr.hasTextContaining("Fullscreen", Duration.ofSeconds(2)),
                "The Fullscreen button should show");
        if (cr.unallocatedBannerShown()) System.out.println(">>> unallocated-costs banner shown");
        screenshot("cost-report-current");
    }

    @Test
    @Order(3)
    @DisplayName("ACR-03 · Company filter lists \"All companies\" first; re-picking it reloads the report (nothing saved)")
    void companyFilter() {
        CostReportPage cr = openLive();
        assertTrue(cr.liveError().isEmpty(), "Current CR is unavailable: " + cr.liveError());
        List<String> options = cr.spinnerOptions("spCompany");
        System.out.println(">>> company options: " + options);
        assertFalse(options.isEmpty(), "The company filter should list options");
        assertEquals("All companies", options.get(0), "\"All companies\" should be the first company option");
        assertTrue(cr.pickSpinnerOption("spCompany", "All companies"), "Picking \"All companies\" should work");
        assertTrue(cr.waitLiveLoaded(Duration.ofSeconds(90)), "The report should reload after a filter change");
        assertEquals("All companies", cr.spinnerValue("spCompany"));
        List<String> budgets = cr.spinnerOptions("spBudget");
        List<String> currencies = cr.spinnerOptions("spCurrency");
        System.out.println(">>> budgets " + budgets + " · currencies " + currencies);
        assertFalse(budgets.isEmpty(), "The budget filter should list a version (or \"Live budget\")");
        assertFalse(currencies.isEmpty(), "The currency filter should list a currency");
    }

    @Test
    @Order(4)
    @DisplayName("ACR-04 · The week-to-date date opens the date picker; Cancel keeps the date")
    void wtdPickerCancel() {
        CostReportPage cr = openLive();
        assertTrue(cr.liveError().isEmpty(), "Current CR is unavailable: " + cr.liveError());
        String before = cr.wtdDate();
        assertTrue(cr.openWtdPicker(), "Tapping the date should open the system date picker");
        cr.cancelPicker();
        assertEquals(before, cr.wtdDate(), "Cancel must leave the week-to-date date as it was");
    }

    @Test
    @Order(5)
    @DisplayName("ACR-05 · Fullscreen opens the table in landscape with Close; Close returns to Current CR in portrait")
    void fullscreenViewer() {
        CostReportPage cr = openLive();
        assertTrue(cr.liveError().isEmpty(), "Current CR is unavailable: " + cr.liveError());
        assertTrue(cr.openFullscreen(), "\"⛶ Fullscreen\" should open the table viewer");
        assertTrue(cr.isLandscape(), "The table viewer forces landscape");
        screenshot("cost-report-fullscreen");
        assertTrue(cr.closeFullscreen(), "Close should leave the viewer");
        assertFalse(cr.isLandscape(), "Cost Report is portrait again after Close");
        assertTrue(cr.wtdBarShown(), "Back on Current CR");
    }

    @Test
    @Order(6)
    @DisplayName("ACR-06 · Posted CRs: rows with a cadence chip, period, \"Posted to ledger\" (or \"No posted cost reports yet\"); pull to refresh keeps the list")
    void postedList() {
        CostReportPage cr = open();
        cr.openTab("Posted CRs");
        assertTrue(cr.waitPostedLoaded(Duration.ofSeconds(45)), "Posted CRs should load. Screen: " + cr.describeScreen());
        List<CostReportPage.PostedRow> rows = cr.postedRows();
        if (rows.isEmpty()) {
            String empty = cr.postedEmptyText();
            System.out.println(">>> Posted CRs empty: " + empty);
            assertTrue(empty.startsWith("No posted cost reports yet") || empty.startsWith("Couldn't load cost reports"),
                    "Empty list should say \"No posted cost reports yet\" (or the load error). Got: " + empty);
            return;
        }
        for (CostReportPage.PostedRow r : rows) {
            System.out.println(">>> posted: " + r);
            assertTrue(CostReportPage.CADENCES.contains(r.cadence()), "Unknown cadence chip: " + r.cadence());
            assertEquals("Posted to ledger", r.ledger());
            assertTrue(r.period().contains("→") || r.period().equals("—"), "Period reads \"d MMM yyyy → d MMM yyyy\": " + r.period());
        }
        int before = rows.size();
        cr.pullToRefresh();
        assertTrue(cr.waitPostedLoaded(Duration.ofSeconds(30)), "The list should reload after pull to refresh");
        assertTrue(cr.postedRows().size() >= Math.min(before, 1), "Pull to refresh should keep the posted list");
        screenshot("cost-report-posted");
    }

    @Test
    @Order(7)
    @DisplayName("ACR-07 · A post's page (the web kit's newest post when listed): CADENCE / PERIOD / POSTED / BY, note, View Cost Report → viewer → Close")
    void postedDetail() {
        CostReportPage cr = open();
        cr.openTab("Posted CRs");
        assertTrue(cr.waitPostedLoaded(Duration.ofSeconds(45)), "Posted CRs should load");
        List<CostReportPage.PostedRow> rows = cr.postedRows();
        assertTrue(!rows.isEmpty(), "No posted cost reports in the project — run the web Cost Report kit (CR-21) first");

        String url = String.valueOf(KitState.read("cost-report").getOrDefault("lastSnapshotUrl", ""));
        String kitId = url.contains("/") ? url.substring(url.lastIndexOf('/') + 1) : "";
        int pick = 0;
        boolean matched = false;
        if (!kitId.isEmpty()) {
            // The web kit's post is an AD-HOC row; open AD-HOC rows until the footer id matches.
            for (int i = 0; i < Math.min(rows.size(), 6) && !matched; i++) {
                if (!"AD-HOC".equals(rows.get(i).cadence())) continue;
                if (!cr.openPostedRow(i) || !cr.waitDetailLoaded(Duration.ofSeconds(30))) continue;
                if (cr.footerMeta().contains(kitId)) { matched = true; pick = i; break; }
                cr.toolbarBack();
                cr.waitPostedLoaded(Duration.ofSeconds(15));
                rows = cr.postedRows();
            }
        }
        if (!matched) {
            System.out.println(">>> the web kit's post (" + (kitId.isEmpty() ? "none recorded" : kitId)
                    + ") isn't among the newest rows — checking the newest post instead");
            assertTrue(cr.openPostedRow(pick), "Tapping a row should open \"Posted Cost Report\"");
            assertTrue(cr.waitDetailLoaded(Duration.ofSeconds(30)), "The post's page should load");
        }
        assertTrue(cr.detailError().isEmpty(), "The post's page failed to load: " + cr.detailError());
        assertFalse(cr.detailTitle().isEmpty(), "The post's title should show");
        String[] cad = cr.meta("metaCadence"), per = cr.meta("metaPeriod"), pos = cr.meta("metaPosted"), by = cr.meta("metaBy");
        System.out.println(">>> post: " + cr.detailTitle() + " | note=" + cr.postNote() + " | " + String.join("=", cad)
                + " | " + String.join("=", per) + " | " + String.join("=", pos) + " | " + String.join("=", by));
        assertEquals("CADENCE", cad[0]);
        assertEquals("PERIOD", per[0]);
        assertEquals("POSTED", pos[0]);
        assertEquals("BY", by[0]);
        assertTrue(pos[1].contains("Posted to ledger"), "POSTED reads \"… · Posted to ledger\": " + pos[1]);
        if (matched) {
            assertEquals("Ad-hoc", cad[1], "The web kit posts a Custom (Ad-hoc) report");
            assertTrue(cr.postNote().contains("e2e post"), "The web kit's note \"e2e post …\" should show: " + cr.postNote());
        }
        assertTrue(cr.viewReport(), "\"View Cost Report\" should open the table viewer");
        assertTrue(cr.closeFullscreen(), "Close should leave the viewer");
        assertTrue(cr.waitToolbarTitle("Posted Cost Report", Duration.ofSeconds(5)), "Back on the post's page");
        screenshot("cost-report-post-detail");
    }

    /** The Cost Report's columns in the web permission grid (zillit_web/e2e/cost-report/cr.js TOOL). */
    private static final List<String> CR_TOOL = List.of("Cost Report", "Cost Reports");

    @Test
    @Order(8)
    @DisplayName("ACR-08 · Without the Cost Report right (web CR-01): the web takes user1's Viewing → inside, Android sends user1 out of Cost Report (no message); the Tools row is gone; Viewing given back → the row returns")
    void withoutTheRight() {
        requireDataChanges("takes user1's Cost Report Viewing away on the web and gives it back");
        Phone p = phone("user1");
        // A record left by a stopped run is put back first.
        Object stale = KitState.read("android-cost-report").get("viewingTaken");
        if (stale != null) {
            web("cost-report", "ACR-08 put back an earlier run's Viewing", WebSteps.from("./rights.mjs", "restore", stale));
            AdDashboardTest.clearRecord("android-cost-report", "viewingTaken");
        }
        CostReportPage cr = open();
        List<Object> r = web("cost-report", "ACR-08 take Viewing", WebSteps.from("./rights.mjs", "seed", List.of(
                Map.of("who", person("user1"), "tools", CR_TOOL, "set", Map.of("Viewing", false)))));
        Object record = r.get(0);
        AdDashboardTest.recordOnce("android-cost-report", "viewingTaken", record);
        List<String> problems = new ArrayList<>();
        try {
            Object first = record instanceof List<?> l && !l.isEmpty() ? l.get(0) : null;
            assertNotNull(first instanceof Map<?, ?> m ? m.get("before") : null, p.who().name()
                    + " is a project admin (no permission-grid row): admins keep Cost Report without Viewing "
                    + "(ToolAccessGuard.kt:70-71) — this case needs a crew login as user1");
            // Inside: ToolAccessGuard takes the user back to the bottom navigation, silently (ToolAccessGuard.kt:150-163).
            boolean out = false;
            long deadline = System.currentTimeMillis() + 30_000;
            while (System.currentTimeMillis() < deadline && !out) {
                out = p.onBottomNav() && !cr.isOpen(Duration.ofSeconds(1));
                if (!out) pause(1500);
            }
            System.out.println(">>> Viewing taken while inside Cost Report: sent out=" + out + " · screen: " + cr.describeScreen());
            if (!out) problems.add("With Viewing taken away while inside, Android stayed in Cost Report for 30 s. Screen: "
                    + cr.describeScreen());
            // The Tools row: hidden without Viewing (Tools.kt:349). A relaunch refreshes the rights if the socket missed it.
            p.goHome(project());
            boolean listed = toolsListsCostReport(p);
            if (listed) {
                p.relaunch();
                p.enterProject(project(), Duration.ofSeconds(90));
                listed = toolsListsCostReport(p);
            }
            System.out.println(">>> Tools row \"Cost Report\" without Viewing listed=" + listed);
            if (listed) problems.add("Without Viewing, user1's Tools still lists \"Cost Report\"");
        } finally {
            web("cost-report", "ACR-08 give Viewing back", WebSteps.from("./rights.mjs", "restore", record));
            AdDashboardTest.clearRecord("android-cost-report", "viewingTaken");
        }
        // Back: the row returns and opens.
        openTool(p, CostReportPage.TOOL_NAMES);
        assertTrue(new CostReportPage(p.driver).isOpen(Duration.ofSeconds(20)),
                "With Viewing given back, Cost Report should open again. Screen: " + cr.describeScreen());
        assertTrue(problems.isEmpty(), String.join(" | ", problems));
        screenshot("cost-report-without-right");
    }

    private boolean toolsListsCostReport(Phone p) {
        ToolsPage tools = new ToolsPage(p.driver);
        if (!tools.openToolsTab() || !tools.isLoaded(Duration.ofSeconds(15))) return true;
        tools.searchTools("Cost Report");
        boolean listed = tools.toolNames().stream().anyMatch(n -> n.equalsIgnoreCase("Cost Report"));
        tools.clearSearch();
        return listed;
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
