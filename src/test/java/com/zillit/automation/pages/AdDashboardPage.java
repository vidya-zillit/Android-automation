package com.zillit.automation.pages;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Tools → AD DASHBOARD. XML Activities with resource ids (code survey of
 * origin/development, 21 Nov 2026, android-map-ad-dashboard-supporting-artistes.md).
 * Toolbar titles ({@code headerText}) are textAllCaps, so they read in CAPITALS.
 *
 * <ul>
 *   <li>Home "AD DASHBOARD": two code-built cards (no ids) "Reports" / "Artistes".</li>
 *   <li>Section "REPORTS": "Wrap Report", "SAG-Aftra Exhibit G". Section "ARTISTES":
 *       SCHEDULE / ARTISTES / SHOOT DAY rows ({@code lTitle}) — none hidden for
 *       users without Posting (unlike iOS / web).</li>
 *   <li>Posting is checked only in Add Extras, the Artiste page, Run Current Day,
 *       Additionals and Submit Day; it is permissive (no rights row = can post).</li>
 *   <li>No Register Delete, no "Remove from the list", no Unverify on Android.</li>
 *   <li>Rates &amp; Config: five sections, one sticky "Save changes" (off until a change; "Rate config
 *       saved" is a toast). Day rates are kvKey / kvVal rows; Day Types dtSelect / dtWorkVal / dtMealVal
 *       with −/+ 15-minute steppers; pay rules, allowances and fees are code-built rows.</li>
 *   <li>Shoot Schedule cards (cardBody: tDay / tDate / tTitle / tStats / tStatus / tPo) under TODAY /
 *       UPCOMING / PAST; any other day than today opens the same runner titled "SHOOT DAY", ungated,
 *       with no future-day read-only (LiveDayActivity.kt:422).</li>
 *   <li>The launcher's Attendance runs today only (AttendanceViewModel.kt:41); the runner's Attendance
 *       rows carry the same marks (Mark present / Time ▾ / Mark absent / Undo) but no "Mark all present".</li>
 * </ul>
 */
public class AdDashboardPage extends IdScreenPage {

    public static final String[] TOOL_NAMES = {"AD Dashboard"};
    public static final List<String> ARTISTE_ROWS = List.of(
            "Run Current Day", "Shoot Schedule",
            "Artiste Register", "Artistes Onboarding", "Agency", "Artiste Queries", "Rates & Config", "PO / Payroll Queue",
            "Today's List", "Add Extras", "Attendance", "Additionals", "Submit Day", "Budget");
    public static final String NO_POSTING = "You don't have posting rights for the AD Dashboard.";

    public AdDashboardPage(AndroidDriver driver) {
        super(driver);
    }

    // ---------------- home + sections ----------------

    public boolean isHome(Duration timeout) {
        return waitToolbarTitle("AD DASHBOARD", timeout)
                && hasText("Reports", Duration.ofSeconds(5)) && hasText("Artistes", Duration.ofSeconds(2));
    }

    public boolean openSection(String card) {
        if (!tapText(card)) return false;
        return waitToolbarTitle(card.toUpperCase(), Duration.ofSeconds(10));
    }

    /** Launcher rows ({@code lTitle}) of the open section, scrolled top → bottom. */
    public List<String> sectionRows() {
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            for (String t : texts("lTitle")) if (!seen.contains(t)) seen.add(t);
            swipeUp();
        }
        scrollToTop();
        return seen;
    }

    /** Taps a launcher row by title and waits for its screen title. */
    /**
     * Scrolls to a dashboard row, lets the list settle, taps it and waits for {@code title}. Tapped once more if the screen
     * didn't change. A tap that lands while the list is still flinging only stops the scroll (24 Nov, AAD-07: "Attendance"
     * was on screen and the tap opened nothing).
     */
    public boolean openRow(String row, String title) {
        if (!scrollToText(row)) return false;
        for (int attempt = 0; attempt < 2; attempt++) {
            pause(700);
            if (!tapText(row)) return false;
            if (waitToolbarTitle(title, Duration.ofSeconds(attempt == 0 ? 8 : 15))) return true;
            if (!hasText(row)) return false; // it went somewhere else: don't tap again
        }
        return false;
    }

    /** A button's text, scrolled into view first ("" when it isn't there). */
    public String buttonText(String id) {
        scrollToId(id);
        return textOf(id);
    }

    /** "Budget" → AlertDialog "Budget" / "Coming Soon" / OK. */
    public boolean budgetComingSoon() {
        if (!scrollToText("Budget") || !tapText("Budget")) return false;
        boolean shown = hasText("Coming Soon", Duration.ofSeconds(5));
        tapDialogButton("OK");
        return shown;
    }

    // ---------------- register ----------------

    public String registerCount() { return textOf("count"); }

    public List<String> registerNames() { return texts("tName"); }

    public List<String> registerStatuses() { return texts("tStatus"); }

    public boolean addArtisteButtonShown() {
        return shown("addBtn", Duration.ofSeconds(3)) || hasDesc("Add artiste", Duration.ofSeconds(1));
    }

    public boolean openFilters() {
        if (!tapId("filterBtn")) return false;
        return hasText("Apply filters", Duration.ofSeconds(5));
    }

    /** Filters sheet: a facet row (fEngagement / fUnion / fOnboarding) → picker option. */
    public boolean pickFacet(String rowId, String option) {
        if (!tapId(rowId)) return false;
        if (!shown("pTitle", Duration.ofSeconds(5))) return false;
        for (WebElement r : rows("rTitle")) {
            try {
                if (option.equals(String.valueOf(r.getText()).trim())) {
                    r.click();
                    pause(800);
                    return true;
                }
            } catch (WebDriverException ignored) {
            }
        }
        back();
        return false;
    }

    public List<String> pickerOptions(String rowId) {
        List<String> out = new ArrayList<>();
        if (!tapId(rowId) || !shown("pTitle", Duration.ofSeconds(5))) return out;
        out.addAll(texts("rTitle"));
        back();
        return out;
    }

    private List<WebElement> rows(String id) {
        try {
            return driver.findElements(byId(id));
        } catch (WebDriverException e) {
            return List.of();
        }
    }

    public void applyFilters() {
        tapId("fApply");
        pause(1500);
    }

    public void resetFilters() {
        if (openFilters()) {
            tapId("fReset");
            applyFilters();
        }
    }

    public boolean openArtiste(String nameOrCode) {
        typeIn("search", nameOrCode);
        for (WebElement n : rows("tName")) {
            try {
                n.click();
                return waitToolbarTitle("ARTISTE", Duration.ofSeconds(15)) && waitLoaded(Duration.ofSeconds(30), "avName");
            } catch (WebDriverException ignored) {
            }
        }
        return false;
    }

    // ---------------- external artiste: create, block, unblock (user decision 21 Nov: option 2) ----------------

    /** Register "+" (Add artiste) → "ARTISTES ONBOARDING" (opens on Upload) → the Manual tab. */
    public boolean openAddArtiste() {
        if (!tapId("addBtn") && !tapDesc("Add artiste")) return false;
        if (!waitToolbarTitle("ARTISTES ONBOARDING", Duration.ofSeconds(15))) return false;
        tapId("tabManual");
        return shown("manualMode", Duration.ofSeconds(5)) || shown("firstName", Duration.ofSeconds(3));
    }

    /**
     * Manual → "External" → first / last name, email, category → "Save & add to
     * list" (status pending). It only creates the artiste (no day is booked); the
     * screen closes on success ("Artiste created · &lt;ref&gt;"). Android has no
     * Register Delete, so the artiste stays.
     */
    /** Why the last {@link #createExternalArtiste} didn't save ("" when it did). */
    private String createError = "";

    public String createError() {
        return createError;
    }

    /**
     * Manual tab → External → first / last name and email (each read back; typed again once if it didn't take) → category
     * → "Save & add to list". True once the form has closed. Otherwise {@link #createError} says why: the field that
     * didn't take, the app's toast (OnboardingActivity.submit reports a refused save only in a toast, e.g. "First and last
     * name are required" or the server's error), or the screen. 24 Nov, AAD-12: the form stayed open and showed nothing.
     */
    public boolean createExternalArtiste(String first, String last, String email, String category) {
        createError = "";
        if (!tapId("modeExternal")) {
            createError = "no External mode";
            return false;
        }
        String[][] fields = {{"firstName", first}, {"lastName", last}, {"email", email}};
        for (String[] f : fields) {
            typeIn(f[0], f[1]);
            if (!f[1].equals(textOf(f[0]).trim())) typeIn(f[0], f[1]);
            if (!f[1].equals(textOf(f[0]).trim())) {
                createError = f[0] + " reads '" + textOf(f[0]) + "' after typing '" + f[1] + "'";
                return false;
            }
        }
        if (category != null && !pickSpinner("category", category)) {
            System.out.println(">>> category '" + category + "' not offered — keeping the default");
        }
        scrollToId("createBtn");
        if (!"Save & add to list".equals(textOf("createBtn"))) {
            createError = "the button reads '" + textOf("createBtn") + "'";
            return false;
        }
        if (!tapId("createBtn")) {
            createError = "\"Save & add to list\" couldn't be tapped";
            return false;
        }
        long deadline = System.currentTimeMillis() + 30000;
        String toast = "";
        while (System.currentTimeMillis() < deadline) {
            if (!toolbarTitle().equals("ARTISTES ONBOARDING") && !toolbarTitle().isEmpty()) return true;
            String t = toastText();
            if (!t.isEmpty()) toast = t;
            pause(600);
        }
        createError = toast.isEmpty() ? "the form stayed open with no message" : "the app said \"" + toast + "\"";
        return false;
    }

    /** The toast on screen now (UiAutomator2 exposes it as android.widget.Toast), or "". */
    private String toastText() {
        try {
            for (WebElement t : driver.findElements(By.xpath("//android.widget.Toast"))) {
                String s = t.getText();
                if (s != null && !s.isBlank()) return s.trim();
            }
        } catch (WebDriverException ignored) {
        }
        return "";
    }

    /** Pull-to-refresh the Register, then search; true when a row with the name shows. */
    public boolean registerLists(String name) {
        swipeDown();
        waitLoaded(Duration.ofSeconds(20), "list");
        typeIn("search", name);
        pause(1000);
        return registerNames().stream().anyMatch(n -> n.contains(name));
    }

    /** Waits for the Artiste page's status pill to read {@code status}. */
    public boolean waitStatus(String status, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (status.equalsIgnoreCase(textOf("avStatusPill"))) return true;
            pause(600);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** "Block" → AlertDialog "Block artiste" (optional reason) → "Block" → pill "Blocked". */
    public boolean block(String reason) {
        scrollToId("blockBtn");
        if (!"Block".equals(textOf("blockBtn")) || !tapId("blockBtn")) return false;
        if (!hasText("Block artiste", Duration.ofSeconds(6))) return false;
        if (!reason.isEmpty()) typeInField("Reason for blocking", reason);
        tapDialogButton("Block");
        return waitStatus("Blocked", Duration.ofSeconds(20));
    }

    /** "Unblock" (no confirmation on Android) → pill back to "Pending". */
    public boolean unblock() {
        scrollToId("blockBtn");
        if (!"Unblock".equals(textOf("blockBtn")) || !tapId("blockBtn")) return false;
        return waitStatus("Pending", Duration.ofSeconds(20));
    }

    /** Write-action buttons visible on the Artiste page (for gating checks — never tapped here). */
    public List<String> artisteActions() {
        List<String> out = new ArrayList<>();
        for (String id : new String[]{"editBtn", "blockBtn", "verifyBtn", "portalBtn"}) {
            String t = textOf(id);
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    // ---------------- add extras ----------------

    /** Add Extras: the lock line when posting is off or the day is submitted, else "". */
    public String addExtrasLock() {
        waitLoaded(Duration.ofSeconds(20), "addForm", "addLocked");
        return textOf("addLocked");
    }

    public boolean addFormShown() {
        return shown("addForm", Duration.ofSeconds(3));
    }

    // ---------------- today's list ----------------

    public String kpi(String id) { return textOf(id); }

    public List<String> todayNames() { return texts("tName"); }

    /** Opens a row's day sheet (no write: the "Present" button is never tapped). */
    public boolean openTodaySheet(String name) {
        for (WebElement n : rows("tName")) {
            try {
                if (name == null || name.equals(String.valueOf(n.getText()).trim())) {
                    n.click();
                    return shown("sClose", Duration.ofSeconds(6));
                }
            } catch (WebDriverException ignored) {
            }
        }
        return false;
    }

    public List<String> sheetKvLabels() { return texts("kvLabel"); }

    public void closeSheet() {
        if (!tapId("sClose")) back();
    }

    /** "Export" → the system share chooser; backs out without sharing. True if the app was left / a chooser showed. */
    public boolean exportOpensChooser() {
        if (!tapId("exportChip")) return false;
        pause(2500);
        boolean chooser = !driver.getCurrentPackage().contains("zillit")
                || hasTextContaining("Export Today", Duration.ofSeconds(3))
                || present(AppiumBy.id("android:id/resolver_list"), Duration.ofSeconds(1))
                || present(AppiumBy.androidUIAutomator("new UiSelector().textMatches(\"(?i)share.*\")"), Duration.ofSeconds(1));
        back();
        pause(800);
        return chooser;
    }

    // ---------------- submit day ----------------

    public String submitBanner() {
        waitLoaded(Duration.ofSeconds(30), "sdBanner", "sdEmpty");
        return textOf("sdBanner");
    }

    public boolean submitEnabled() {
        // Not submitEnabledId: its UiScrollable swipe lands on the sign-off pad and never reaches the button (see signOff).
        scrollSubmitPageTo("submitBtn");
        WebElement b = el("submitBtn");
        try {
            return b != null && b.isEnabled();
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** True when the button with this id is displayed and enabled. */
    public boolean submitEnabledId(String id) {
        scrollToId(id);
        WebElement b = el(id);
        try {
            return b != null && b.isEnabled();
        } catch (WebDriverException e) {
            return false;
        }
    }

    // ---------------- reports ----------------

    public List<String> reportNames() { return texts("rName"); }

    public List<String> reportStatuses() { return texts("rStatus"); }

    public boolean reportTodayShown() { return shown("rToday", Duration.ofSeconds(2)); }

    // ---------------- queries ----------------

    public boolean openQuery(String titleContains) {
        typeIn("search", titleContains);
        for (WebElement t : rows("qTitle")) {
            try {
                if (String.valueOf(t.getText()).contains(titleContains)) {
                    t.click();
                    return shown("replyInput", Duration.ofSeconds(15)) || shown("hTitle", Duration.ofSeconds(5));
                }
            } catch (WebDriverException ignored) {
            }
        }
        return false;
    }

    public boolean sendReply(String text) {
        scrollToId("replyInput");
        typeIn("replyInput", text);
        if (!tapId("sendBtn")) return false;
        pause(2500);
        return hasTextContaining(text, Duration.ofSeconds(10)) || scrollToText(text);
    }

    /** The query thread's composer is shown (hidden once the query is resolved: AdQueryDetailActivity.kt:175). */
    public boolean composerShown() {
        scrollToId("replyInput");
        return shown("replyInput", Duration.ofSeconds(3));
    }

    // =====================================================================================
    // 22 Nov additions (the user's setup spec): Rates & Config, tomorrow's day, the per-day
    // runner opened from Shoot Schedule ("SHOOT DAY"), Additionals tiles, Submit Day reads.
    // Labels confirmed in Zillit-Android origin/development (cc3dc2a96).
    // =====================================================================================

    /** The 8 day-rate categories, in the app's order (RatesConfigActivity.kt categoryLabels). */
    public static final List<String> CATEGORIES = List.of(
            "Chaperone", "Crowd", "Featured Artist", "General SA", "Photo Double", "Special Ability", "Stand-in", "Walk-on");

    /** XPath predicate for an exact resource-id name, whatever the flavour's package prefix. */
    protected static String rid(String id) {
        return "substring-after(@resource-id,':id/')='" + id + "'";
    }

    /** XPath string literal (handles ' and "). */
    protected static String xlit(String s) {
        if (!s.contains("'")) return "'" + s + "'";
        if (!s.contains("\"")) return "\"" + s + "\"";
        return "concat('" + s.replace("'", "',\"'\",'") + "')";
    }

    private List<WebElement> xp(String xpath) {
        try {
            return driver.findElements(org.openqa.selenium.By.xpath(xpath));
        } catch (WebDriverException e) {
            return List.of();
        }
    }

    private static String txt(WebElement e) {
        try {
            String t = e.getText();
            return t == null ? "" : t.trim();
        } catch (WebDriverException x) {
            return "";
        }
    }

    /** The texts of every TextView inside a container (code-built cards with no ids). */
    public List<String> childTexts(String containerId) {
        List<String> out = new ArrayList<>();
        if (el(containerId) == null) scrollToId(containerId);
        WebElement c = el(containerId);
        if (c == null) return out;
        try {
            for (WebElement t : c.findElements(org.openqa.selenium.By.className("android.widget.TextView"))) {
                String s = txt(t);
                if (!s.isEmpty()) out.add(s);
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    /** Texts of {@code id} collected while scrolling down (deduped, in order), then back to the top. */
    public List<String> textsScrolled(String id, int swipes) {
        List<String> seen = new ArrayList<>();
        int stable = 0;
        for (int i = 0; i <= swipes && stable < 2; i++) {
            int before = seen.size();
            for (String t : texts(id)) if (!seen.contains(t)) seen.add(t);
            stable = seen.size() == before && i > 0 ? stable + 1 : 0;
            if (i < swipes) swipeUp();
        }
        scrollToTop();
        return seen;
    }

    // ---------------- Rates & Config ----------------

    /** Section 04 → "Independent Film Rates" (CAPS) → the day-rate rows' categories (kvKey). */
    public List<String> dayRateCategories() {
        scrollToText("INDEPENDENT FILM RATES");
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            for (String t : texts("kvKey")) if (!seen.contains(t)) seen.add(t);
            if (seen.containsAll(CATEGORIES)) break;
            swipeUp();
        }
        return seen;
    }

    /** The money shown on a category's day-rate row ("£100.00"), or "" when not found. */
    public String dayRateShown(String category) {
        scrollToText(category);
        List<WebElement> v = xp("//*[" + rid("kvKey") + " and @text=" + xlit(category) + "]/../*[" + rid("kvVal") + "]");
        return v.isEmpty() ? "" : txt(v.get(0));
    }

    /** Taps a category's day-rate row → AlertDialog titled with the category; returns the dialog's current amount, or null. */
    public String openDayRate(String category) {
        scrollToText(category);
        List<WebElement> k = xp("//*[" + rid("kvKey") + " and @text=" + xlit(category) + "]/..");
        if (k.isEmpty()) return null;
        try {
            k.get(0).click();
        } catch (WebDriverException e) {
            return null;
        }
        if (!present(org.openqa.selenium.By.id("android:id/button1"), Duration.ofSeconds(6))) return null;
        List<WebElement> f = fields();
        return f.isEmpty() ? null : txt(f.get(0));
    }

    /** The open amount dialog: type {@code amount} → "Set". */
    public boolean setDialogAmount(String amount) {
        List<WebElement> f = fields();
        if (f.isEmpty()) return false;
        try {
            f.get(0).click();
            f.get(0).clear();
            if (!amount.isEmpty()) f.get(0).sendKeys(amount);
        } catch (WebDriverException e) {
            return false;
        }
        hideKeyboard();
        return tapDialogButton("Set");
    }

    /** "Save changes" (sticky bar): true once it has gone off again (saved, reloaded) — "Rate config saved" is a toast. */
    public boolean saveConfig() {
        if (!submitEnabledId("saveConfigBtn")) return false;
        if (!tapId("saveConfigBtn")) return false;
        long deadline = System.currentTimeMillis() + 30000;
        while (System.currentTimeMillis() < deadline) {
            pause(1000);
            WebElement b = el("saveConfigBtn");
            try {
                if (b != null && !b.isEnabled() && "Save changes".equals(txt(b))) {
                    waitLoaded(Duration.ofSeconds(20), "statSections");
                    return true;
                }
            } catch (WebDriverException ignored) {
            }
        }
        return false;
    }

    /** Day Types rows: "SELECT · WORK · MEAL" per row (dtSelect / dtWorkVal / dtMealVal). */
    public List<String> dayTypeRows() {
        scrollToId("dayTypesCard");
        List<String> sel = texts("dtSelect"), work = texts("dtWorkVal"), meal = texts("dtMealVal");
        List<String> out = new ArrayList<>();
        for (int i = 0; i < sel.size(); i++) {
            out.add(sel.get(i) + " · WORK " + (i < work.size() ? work.get(i) : "?") + " · MEAL " + (i < meal.size() ? meal.get(i) : "?"));
        }
        return out;
    }

    private WebElement last(String id) {
        try {
            List<WebElement> l = driver.findElements(byId(id));
            return l.isEmpty() ? null : l.get(l.size() - 1);
        } catch (WebDriverException e) {
            return null;
        }
    }

    /**
     * "+ Add day type" → the new (last) row's WORK "+" and MEAL "+" (15-minute steps) → its values →
     * the row removed again ("✕"). Nothing is saved. Returns [work, meal] after one step each, or null.
     */
    public String[] tryDayTypeSteppers() {
        scrollToId("addDayTypeBtn");
        if (!tapId("addDayTypeBtn")) return null;
        pause(800);
        scrollToId("dayTypesCard");
        WebElement wp = last("dtWorkPlus"), mp = last("dtMealPlus");
        if (wp == null || mp == null) return null;
        try {
            wp.click();
            pause(400);
            mp.click();
            pause(400);
        } catch (WebDriverException e) {
            return null;
        }
        WebElement wv = last("dtWorkVal"), mv = last("dtMealVal");
        String[] out = {wv == null ? "" : txt(wv), mv == null ? "" : txt(mv)};
        WebElement rm = last("dtRemove");
        try {
            if (rm != null) rm.click();
        } catch (WebDriverException ignored) {
        }
        pause(600);
        return out;
    }

    /** Non-union Pay Breakdown: the group headers ("OVERTIMES · 2", …) and rule rows. */
    public List<String> payBreakdownTexts() {
        scrollToText("NON-UNION PAY BREAKDOWN");
        return childTexts("payBreakdownCard");
    }

    /** The Overtimes group's "+ Add" → AlertDialog "Overtime rule"; returns the dialog's texts, then Cancel. */
    public List<String> peekOvertimeRuleDialog() {
        scrollToText("NON-UNION PAY BREAKDOWN");
        List<WebElement> add = xp("//*[" + rid("payBreakdownCard") + "]//*[@text='+ Add']");
        List<String> out = new ArrayList<>();
        if (add.isEmpty()) return out;
        try {
            add.get(0).click();
        } catch (WebDriverException e) {
            return out;
        }
        if (!hasText("Overtime rule", Duration.ofSeconds(6))) return out;
        out.addAll(screenTexts());
        tapDialogButton("Cancel");
        return out;
    }

    /** Union Pay Breakdown rows (label + SAVED / UNSAVED) or its empty text. */
    public List<String> unionTexts() {
        scrollToText("Union Pay Breakdown");
        scrollToId("unionsCard");
        return childTexts("unionsCard");
    }

    /** Taps a saved union row → bottom sheet "Day rate per category"; returns its texts, then "Done". */
    public List<String> openUnionRates(String label) {
        List<String> out = new ArrayList<>();
        scrollToText(label);
        if (!tapText(label)) return out;
        if (!hasText("Day rate per category", Duration.ofSeconds(20))) return out;
        for (int i = 0; i < 3; i++) {
            for (String t : screenTexts()) if (!out.contains(t)) out.add(t);
            if (out.containsAll(CATEGORIES)) break;
            swipeUp();
        }
        if (!scrollToText("Done") || !tapText("Done")) back();
        pause(800);
        return out;
    }

    /** What the union add flow showed (nothing is saved: the screen is left without "Save changes"). */
    public record UnionFlow(boolean territoryPicker, String territory, List<String> agreements, String agreement, List<String> rates) {
    }

    /**
     * "+ Add Union Pay Breakdown" → picker "Select territory" → {@code territory} → picker "Select agreement" →
     * its first agreement → bottom sheet "Day rate per category" (its texts) → "Done". The agreement is only
     * held in memory ("Unsaved") until "Save changes", which this never taps (RatesConfigActivity.kt onAgreementPicked).
     */
    public UnionFlow peekUnionAddFlow(String territory) {
        scrollToId("addUnionBtn");
        if (!tapId("addUnionBtn") || !hasText("Select territory", Duration.ofSeconds(8))) {
            return new UnionFlow(false, "", List.of(), "", List.of());
        }
        typeIn("pSearch", territory);
        boolean picked = false;
        for (WebElement r : rows("rTitle")) {
            if (territory.equals(txt(r))) {
                try {
                    r.click();
                    picked = true;
                } catch (WebDriverException ignored) {
                }
                break;
            }
        }
        if (!picked) {
            back();
            return new UnionFlow(true, "", List.of(), "", List.of());
        }
        if (!hasText("Select agreement", Duration.ofSeconds(25))) return new UnionFlow(true, territory, List.of(), "", List.of());
        List<String> agreements = texts("rTitle");
        List<WebElement> rs = rows("rTitle");
        if (rs.isEmpty()) {
            back();
            return new UnionFlow(true, territory, agreements, "", List.of());
        }
        String agreement = txt(rs.get(0));
        try {
            rs.get(0).click();
        } catch (WebDriverException e) {
            back();
            return new UnionFlow(true, territory, agreements, "", List.of());
        }
        List<String> rates = new ArrayList<>();
        if (hasText("Day rate per category", Duration.ofSeconds(25))) {
            for (int i = 0; i < 3; i++) {
                for (String t : screenTexts()) if (!rates.contains(t)) rates.add(t);
                if (rates.containsAll(CATEGORIES)) break;
                swipeUp();
            }
            if (!scrollToText("Done") || !tapText("Done")) back();
            pause(800);
        }
        return new UnionFlow(true, territory, agreements, agreement, rates);
    }

    // ---------------- Add Extras: book an existing artiste ----------------

    /** "Existing artiste" → picker "Select artiste" → search → the row → "Add to the Day’s List"; true once "On this day" lists them. */
    public boolean bookExisting(String name) {
        scrollToId("existingPicker");
        if (!tapId("existingPicker") || !hasText("Select artiste", Duration.ofSeconds(8))) return false;
        typeIn("pSearch", name);
        boolean picked = false;
        for (WebElement r : rows("rTitle")) {
            if (txt(r).contains(name)) {
                try {
                    r.click();
                    picked = true;
                } catch (WebDriverException ignored) {
                }
                break;
            }
        }
        if (!picked) {
            back();
            return false;
        }
        pause(800);
        scrollToId("submitBtn");
        if (!"Add to the Day’s List".equals(textOf("submitBtn")) || !tapId("submitBtn")) return false;
        long deadline = System.currentTimeMillis() + 30000;
        while (System.currentTimeMillis() < deadline) {
            pause(1500);
            if (dayListHas(name)) return true;
        }
        return false;
    }

    /** Add Extras → "On this day" lists {@code name} (tName rows). */
    public boolean dayListHas(String name) {
        if (texts("tName").stream().anyMatch(n -> n.contains(name))) return true;
        scrollToId("dayList");
        return texts("tName").stream().anyMatch(n -> n.contains(name)) || scrollToText(name);
    }

    // ---------------- Shoot Schedule ----------------

    /** One Shoot Schedule card: its section (TODAY / UPCOMING / PAST) and texts. */
    public record ScheduleCard(String section, String sd, String date, String title, String stats, String status, String po) {
        public String key() { return sd + " · " + date; }

        public int saCount() {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+) SAs?").matcher(stats);
            return m.find() ? Integer.parseInt(m.group(1)) : 0;
        }

        @Override
        public String toString() {
            return section + ": " + sd + " " + date + " · " + title + " " + stats + " · " + status + (po.isEmpty() ? "" : " · " + po);
        }
    }

    private static String childOf(WebElement parent, org.openqa.selenium.By by) {
        try {
            List<WebElement> l = parent.findElements(by);
            return l.isEmpty() ? "" : txt(l.get(0));
        } catch (WebDriverException e) {
            return "";
        }
    }

    /** Every card, top to bottom, with the section it sits under (the list scrolls; sections are CAPS). */
    public List<ScheduleCard> scheduleCards() {
        waitLoaded(Duration.ofSeconds(40), "tSection", "tTitle");
        java.util.LinkedHashMap<String, ScheduleCard> seen = new java.util.LinkedHashMap<>();
        String current = "";
        int stable = 0;
        for (int i = 0; i < 12 && stable < 2; i++) {
            int before = seen.size();
            List<Object[]> items = new ArrayList<>();
            for (WebElement h : rows("tSection")) {
                try {
                    items.add(new Object[]{h.getRect().getY(), "S", txt(h).toUpperCase()});
                } catch (WebDriverException ignored) {
                }
            }
            for (WebElement c : rows("cardBody")) {
                try {
                    items.add(new Object[]{c.getRect().getY(), "C", c});
                } catch (WebDriverException ignored) {
                }
            }
            items.sort(java.util.Comparator.comparingInt(o -> (Integer) o[0]));
            boolean first = true;
            for (Object[] it : items) {
                if ("S".equals(it[1])) {
                    current = (String) it[2];
                    first = false;
                    continue;
                }
                WebElement c = (WebElement) it[2];
                ScheduleCard card = new ScheduleCard(current, childOf(c, byId("tDay")), childOf(c, byId("tDate")),
                        childOf(c, byId("tTitle")), childOf(c, byId("tStats")), childOf(c, byId("tStatus")), childOf(c, byId("tPo")));
                if (first && seen.containsKey(card.key())) current = seen.get(card.key()).section();
                first = false;
                ScheduleCard k = new ScheduleCard(current, card.sd(), card.date(), card.title(), card.stats(), card.status(), card.po());
                if (k.sd().isEmpty() && k.date().isEmpty()) continue;
                // A card clipped at the screen edge may miss its lower texts: keep the fuller reading, first section.
                seen.merge(k.key(), k, (a, b) -> a.status().isEmpty() && !b.status().isEmpty()
                        ? new ScheduleCard(a.section(), b.sd(), b.date(), b.title(), b.stats(), b.status(), b.po()) : a);
            }
            stable = seen.size() == before ? stable + 1 : 0;
            swipeUp();
        }
        scrollToTop();
        return new ArrayList<>(seen.values());
    }

    /** Taps the card "SD n" on {@code date} (cardBody); true once the runner opens ("SHOOT DAY" for a non-today day). */
    public boolean openScheduleCard(String sd, String date) {
        for (int i = 0; i < 12; i++) {
            for (WebElement c : rows("cardBody")) {
                if (sd.equals(childOf(c, byId("tDay"))) && date.equals(childOf(c, byId("tDate")))) {
                    try {
                        c.click();
                    } catch (WebDriverException e) {
                        return false;
                    }
                    return waitToolbarTitle("SHOOT DAY", Duration.ofSeconds(15)) || waitToolbarTitle("RUN CURRENT DAY", Duration.ofSeconds(3));
                }
            }
            swipeUp();
        }
        return false;
    }

    // ---------------- the day runner (Run Current Day / SHOOT DAY) ----------------

    /** Day Progress cell: 1 Attendance, 2 Mid-Day, 3 Wrap, 4 Submit, 5 Additionals (phaseCellN ids). */
    public void runnerPhase(int cell) {
        scrollToTop();
        tapId("phaseCell" + cell);
        pause(1200);
    }

    /** "Open Additionals  →" (editable) or "View Additionals  →" (the runner is read-only: LiveDayActivity.kt:358-360). */
    public String runnerAdditionalsButton() {
        runnerPhase(5);
        scrollToId("goToAdditionalsBtn");
        return textOf("goToAdditionalsBtn");
    }

    /** The row names of a runner list (aName / wName), scrolling the page. */
    public List<String> runnerNames(String nameId) {
        return textsScrolled(nameId, 6);
    }

    private WebElement rowChild(String nameId, String name, String up, String childId) {
        if (xp("//*[" + rid(nameId) + " and @text=" + xlit(name) + "]").isEmpty()) scrollToText(name);
        List<WebElement> l = xp("//*[" + rid(nameId) + " and @text=" + xlit(name) + "]/" + up + "//*[" + rid(childId) + "]");
        return l.isEmpty() ? null : l.get(0);
    }

    /** Attendance row status pill: "Present" / "Absent" / "Not marked". */
    public String attendanceStatus(String name) {
        WebElement s = rowChild("aName", name, "../..", "aStatus");
        return s == null ? "" : txt(s);
    }

    /** Attendance row buttons shown now (Mark present / Time ▾ / Mark absent / Undo). */
    public List<String> attendanceActions(String name) {
        List<String> out = new ArrayList<>();
        for (String id : new String[]{"aPresentBtn", "aTimeBtn", "aAbsentBtn", "aUndoBtn", "aArrTime", "aAbsentLabel"}) {
            WebElement e = rowChild("aName", name, "../../..", id);
            if (e != null) out.add(txt(e));
        }
        return out;
    }

    private boolean tapRow(String nameId, String name, String up, String childId) {
        WebElement b = rowChild(nameId, name, up, childId);
        if (b == null) return false;
        try {
            b.click();
        } catch (WebDriverException e) {
            return false;
        }
        pause(900);
        return true;
    }

    /** Waits for an attendance row's pill to read {@code status}. */
    public boolean waitAttendance(String name, String status, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (status.equals(attendanceStatus(name))) return true;
            pause(800);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    public boolean markAbsent(String name) {
        return tapRow("aName", name, "../../..", "aAbsentBtn") && waitAttendance(name, "Absent", Duration.ofSeconds(20));
    }

    public boolean undoMark(String name) {
        return tapRow("aName", name, "../../..", "aUndoBtn") && waitAttendance(name, "Not marked", Duration.ofSeconds(20));
    }

    /** "Time ▾" (Enter a specific time) → the 24-hour TimePicker → HH:mm on the row's shoot date → Present. */
    public boolean callInAt(String name, int hour, int minute) {
        return tapRow("aName", name, "../../..", "aTimeBtn") && setPickerTime(hour, minute)
                && waitAttendance(name, "Present", Duration.ofSeconds(20));
    }

    /** The runner's attendance pill ("p/N"). */
    public String arrivalsPill() {
        runnerPhase(1);
        return textOf("arrivalsPill");
    }

    /** Wrap row: its out button text ("Set out", or the out time once wrapped). */
    public String wrapOut(String name) {
        WebElement o = rowChild("wName", name, "../..", "wOut");
        return o == null ? "" : txt(o);
    }

    /** Wrap row "Time ▾" → TimePicker HH:mm → wrapped (the out button shows a time). */
    public boolean wrapAt(String name, int hour, int minute) {
        if (!tapRow("wName", name, "../..", "wTimeBtn") || !setPickerTime(hour, minute)) return false;
        long deadline = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < deadline) {
            if (wrapOut(name).matches("\\d{1,2}:\\d{2}.*")) return true;
            pause(800);
        }
        return false;
    }

    public String wrapPill() {
        runnerPhase(3);
        return textOf("wrapPill");
    }

    // ---------------- Additionals (opened from the runner on a day) ----------------

    public boolean openAdditionalsFromRunner() {
        runnerPhase(5);
        scrollToId("goToAdditionalsBtn");
        if (!tapId("goToAdditionalsBtn")) return false;
        return waitToolbarTitle("ADDITIONALS", Duration.ofSeconds(15)) && waitLoaded(Duration.ofSeconds(30), "tName", "emptyView");
    }

    /** An Additionals row's "Pay £x · Allow. £y" line. */
    public String additionalsLine(String name) {
        WebElement a = rowChild("tName", name, "..", "tAllowances");
        return a == null ? "" : txt(a);
    }

    /** Opens an artiste's Additionals sheet (sName shows). */
    public boolean openAdditionalsSheet(String name) {
        if (xp("//*[" + rid("tName") + " and @text=" + xlit(name) + "]").isEmpty()) scrollToText(name);
        List<WebElement> n = xp("//*[" + rid("tName") + " and @text=" + xlit(name) + "]");
        if (n.isEmpty()) return false;
        try {
            n.get(0).click();
        } catch (WebDriverException e) {
            return false;
        }
        return shown("sName", Duration.ofSeconds(8));
    }

    /** The sheet's allowance / fee tiles: "label|✓-or-empty|+£x". */
    public List<String[]> additionalTiles() {
        List<String[]> out = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            for (WebElement r : rows("rowRoot")) {
                String label = childOf(r, byId("rowLabel"));
                if (label.isEmpty() || out.stream().anyMatch(o -> o[0].equals(label))) continue;
                out.add(new String[]{label, childOf(r, byId("rowCheck")), childOf(r, byId("rowAmt"))});
            }
            if (!out.isEmpty()) break;
            swipeUp();
        }
        return out;
    }

    /** Taps a tile (each tap saves at once); returns its check mark afterwards ("✓" on, "" off), or null. */
    public String toggleTile(String label) {
        if (xp("//*[" + rid("rowLabel") + " and @text=" + xlit(label) + "]").isEmpty()) scrollToText(label);
        List<WebElement> r = xp("//*[" + rid("rowLabel") + " and @text=" + xlit(label) + "]/../..");
        if (r.isEmpty()) return null;
        try {
            r.get(0).click();
        } catch (WebDriverException e) {
            return null;
        }
        pause(2500);
        List<WebElement> c = xp("//*[" + rid("rowLabel") + " and @text=" + xlit(label) + "]/../..//*[" + rid("rowCheck") + "]");
        return c.isEmpty() ? null : txt(c.get(0));
    }

    /** The sheet's bottom "Done" (it only closes; everything saved already). */
    public void closeAdditionalsSheet() {
        if (!tapId("saveBtn")) back();
        pause(1200);
    }

    // ---------------- Submit Day (reads + the past-day submit) ----------------

    /** "Day Summary" rows: label | count | total (payeLabel / payeCount / payeTotal). */
    public List<String[]> summaryRows() {
        scrollToText("DAY SUMMARY");
        List<String> l = texts("payeLabel"), c = texts("payeCount"), t = texts("payeTotal");
        List<String[]> out = new ArrayList<>();
        for (int i = 0; i < l.size(); i++) {
            out.add(new String[]{l.get(i), i < c.size() ? c.get(i) : "", i < t.size() ? t.get(i) : ""});
        }
        return out;
    }

    /** Everything the Submit Day page shows, top to bottom (PO cards are code-built), then back to the top. */
    public List<String> submitPageTexts() {
        List<String> all = screenTextsScrolled(12);
        scrollToTop();
        return all;
    }

    /** The AD sign-off's "Type name" (enough to enable Submit: SubmitDayActivity.kt hasSig). */
    public void typeSignName(String name) {
        signOff(name);
    }

    /**
     * Signs the AD sign-off: types the name into "Type name" and, if the field doesn't hold it, draws a stroke on the pad
     * (either one enables Submit: SubmitDayActivity.kt hasSig = signPad.hasStrokes || signName not blank). Returns "typed",
     * "drawn" or "none".
     * <p>
     * 26 Nov (AAD-23, parked 25 Nov 14:07): the pad (SignaturePadView) asks its parent not to intercept on ACTION_DOWN, so a
     * scroll swipe that starts on it draws instead of scrolling. scrollToId's UiScrollable swipes down the middle of the
     * page, landed on the pad, and "Type name" / "Submit Day &amp; Post PO" never came on screen: nothing was typed and
     * submitEnabled() found no button. Every swipe here starts off the pad.
     */
    public String signOff(String name) {
        if (scrollSubmitPageTo("signName")) {
            typeIn("signName", name);
            if (name.trim().equals(textOf("signName").trim())) return "typed";
        }
        System.out.println(">>> AD sign-off: \"Type name\" " + (el("signName") == null ? "not on screen" : "reads \"" + textOf("signName") + "\"")
                + "; drawing on the pad");
        return drawOnSignPad() ? "drawn" : "none";
    }

    /** A zig-zag stroke inside the sign-off pad (ACTION_MOVE sets hasStrokes). */
    public boolean drawOnSignPad() {
        if (!scrollSubmitPageTo("signPad")) return false;
        WebElement pad = el("signPad");
        if (pad == null) return false;
        org.openqa.selenium.Rectangle r;
        try {
            r = pad.getRect();
        } catch (WebDriverException e) {
            return false;
        }
        int x0 = r.getX() + r.getWidth() / 6, x1 = r.getX() + r.getWidth() * 5 / 6;
        int yTop = r.getY() + r.getHeight() / 3, yBot = r.getY() + r.getHeight() * 2 / 3;
        org.openqa.selenium.interactions.PointerInput finger = new org.openqa.selenium.interactions.PointerInput(
                org.openqa.selenium.interactions.PointerInput.Kind.TOUCH, "finger");
        org.openqa.selenium.interactions.Sequence seq = new org.openqa.selenium.interactions.Sequence(finger, 1);
        seq.addAction(finger.createPointerMove(Duration.ZERO, org.openqa.selenium.interactions.PointerInput.Origin.viewport(), x0, yBot));
        seq.addAction(finger.createPointerDown(0));
        for (int i = 1; i <= 6; i++) {
            int x = x0 + (x1 - x0) * i / 6;
            seq.addAction(finger.createPointerMove(Duration.ofMillis(120), org.openqa.selenium.interactions.PointerInput.Origin.viewport(),
                    x, i % 2 == 1 ? yTop : yBot));
        }
        seq.addAction(finger.createPointerUp(0));
        try {
            driver.perform(java.util.Collections.singletonList(seq));
        } catch (WebDriverException e) {
            return false;
        }
        pause(800);
        return true;
    }

    /** Scrolls SUBMIT DAY down (pad-safe swipes) until the view with this id is on screen and clear of the bottom edge. */
    public boolean scrollSubmitPageTo(String id) {
        int h = driver.manage().window().getSize().getHeight();
        for (int i = 0; i < 14; i++) {
            WebElement e = el(id);
            if (e != null) {
                try {
                    org.openqa.selenium.Rectangle r = e.getRect();
                    if (r.getY() + Math.min(r.getHeight(), h / 6) <= h * 0.86) return true;
                } catch (WebDriverException ignored) {
                }
            }
            submitPageSwipe(true);
        }
        return el(id) != null;
    }

    /** Pad-safe on SUBMIT DAY; elsewhere the same six swipes down as before. */
    @Override
    public void scrollToTop() {
        for (int i = 0; i < 6; i++) submitPageSwipe(false);
    }

    /**
     * One swipe that never starts on the AD sign-off pad (see signOff). Without a pad on screen it is the plain swipe:
     * 72% → 32% of the height (towards the end) or 32% → 72% (back up).
     */
    private void submitPageSwipe(boolean towardsEnd) {
        org.openqa.selenium.Dimension s = driver.manage().window().getSize();
        int h = s.getHeight(), x = s.getWidth() / 2;
        int lo = (int) (h * 0.15), hi = (int) (h * 0.86), dist = (int) (h * 0.40);
        int from = (int) (h * (towardsEnd ? 0.72 : 0.32));
        WebElement pad = el("signPad");
        if (pad != null) {
            try {
                org.openqa.selenium.Rectangle r = pad.getRect();
                int above = r.getY() - 40, below = r.getY() + r.getHeight() + 40;
                if (from > above && from < below) {
                    // Start just past the pad, on the side with more room for the finger to travel.
                    int best = -1, room = -1;
                    for (int c : new int[]{above, below}) {
                        if (c < lo || c > hi) continue;
                        int rm = towardsEnd ? c - lo : hi - c;
                        if (rm > room) {
                            room = rm;
                            best = c;
                        }
                    }
                    if (best >= 0) from = best;
                }
            } catch (WebDriverException ignored) {
            }
        }
        int to = towardsEnd ? Math.max(lo, from - dist) : Math.min(hi, from + dist);
        if (Math.abs(to - from) < h / 20) return;
        swipe(x, from, x, to);
    }

    /** "Submit Day & Post PO" (no confirmation); true once the banner reads "Day N submitted". */
    public boolean submitDayNow() {
        if (!submitEnabled() || !tapId("submitBtn")) return false;
        long deadline = System.currentTimeMillis() + 90000;
        while (System.currentTimeMillis() < deadline) {
            pause(3000);
            if (hasText("Can't submit this day yet", Duration.ofMillis(300))) return false;
            scrollToTop();
            // "Day N submitted · dd MMM, HH:mm. N artistes posted to the PO queue." (SubmitDayActivity.kt rerenderBanner)
            if (textOf("sdBanner").contains("posted to the PO queue")) return true;
        }
        return false;
    }

    // ---------------- the CSV agency list (Artistes Onboarding → Upload → "Choose file" → AGENCY UPLOAD) ----------------

    /**
     * Artistes Onboarding's Upload tab → "Choose file" → "AGENCY UPLOAD" (AgencyUploadActivity: "Choose file",
     * a Total / Valid / Invalid summary, the parsed rows, "Import N valid").
     */
    public boolean openAgencyUpload() {
        tapId("tabUpload");
        if (!shown("chooseFileBtn", Duration.ofSeconds(5))) scrollToId("chooseFileBtn");
        if (!tapId("chooseFileBtn")) return false;
        return waitTitleIgnoringCase("Agency Upload", Duration.ofSeconds(15)) && shown("pickBtn", Duration.ofSeconds(10));
    }

    /** True when the screen shows a text matching {@code regex} (e.g. a Direct PAYE choice). */
    public boolean screenShows(String regex) {
        return present(textMatches(regex), Duration.ofSeconds(1));
    }

    /**
     * "Choose file" → the app's "Choose below" sheet → Document → (a media permission, allowed) → the system picker →
     * the file named {@code fileName} (Downloads, else the picker's search). Returns "" or what stopped it. The
     * upload and the server's preview follow ({@link #waitPreview}).
     */
    public String pickSpreadsheet(String fileName) {
        if (!tapId("pickBtn")) return "no \"Choose file\" on Agency Upload";
        long deadline = System.currentTimeMillis() + 25_000;
        boolean sheetTapped = false;
        while (System.currentTimeMillis() < deadline && !inDocumentsUi()) {
            if (inPermissionController()) {
                tap(textMatches("(?i)^(allow|allow all|while using the app)$"), Duration.ofSeconds(2));
            } else if (!sheetTapped && present(textMatches("(?i)^documents?$"), Duration.ZERO)) {
                sheetTapped = tap(textMatches("(?i)^documents?$"), Duration.ofSeconds(2));
            }
            pause(600);
        }
        if (!inDocumentsUi()) return "the system file picker didn't open (now in " + currentPackage() + "): " + describeScreen();
        pause(1500);
        boolean picked = tapFileNamed(fileName);
        if (!picked && tap(descMatches("(?i)show roots|open navigation drawer"), Duration.ofSeconds(2))) {
            tap(textMatches("(?i)^downloads?$"), Duration.ofSeconds(4));
            pause(1500);
            picked = tapFileNamed(fileName);
        }
        if (!picked && tap(descMatches("(?i)search"), Duration.ofSeconds(2))) {
            try {
                List<WebElement> box = driver.findElements(By.className("android.widget.EditText"));
                if (!box.isEmpty()) {
                    box.get(0).sendKeys(fileName);
                    driver.executeScript("mobile: performEditorAction", java.util.Map.of("action", "search"));
                }
            } catch (WebDriverException ignored) {
            }
            pause(2500);
            picked = tapFileNamed(fileName);
        }
        if (!picked) {
            String seen = describeScreen();
            back();
            pause(800);
            if (inDocumentsUi()) back();
            return "\"" + fileName + "\" isn't offered by the system picker (pushed to /sdcard/Download): " + seen;
        }
        deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline && inDocumentsUi()) pause(500);
        return inDocumentsUi() ? "the system picker didn't close after picking \"" + fileName + "\"" : "";
    }

    /** What Agency Upload shows after the server parsed the file. */
    public record ImportPreview(String total, String valid, String invalid, List<String> names, List<String> subs,
                                List<String> pills, List<String> errors, String importLabel, String error) {
        @Override
        public String toString() {
            return "total " + total + " · valid " + valid + " · invalid " + invalid + " · rows " + names + " " + subs + " " + pills
                    + (errors.isEmpty() ? "" : " errors " + errors) + " · button \"" + importLabel + "\""
                    + (error.isEmpty() ? "" : " · error \"" + error + "\"");
        }
    }

    /** Waits (upload → POST /import/preview) for the summary or the error line; null when neither shows. */
    public ImportPreview waitPreview(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (shown("errorView", Duration.ZERO)) {
                return new ImportPreview("", "", "", List.of(), List.of(), List.of(), List.of(), "", textOf("errorView"));
            }
            if (shown("summary", Duration.ZERO) && !shown("progress", Duration.ZERO) && !"0".equals(textOf("sumTotal"))) {
                pause(800);
                return new ImportPreview(textOf("sumTotal"), textOf("sumValid"), textOf("sumInvalid"), texts("rowName"), texts("rowSub"),
                        texts("rowPill"), texts("rowError"), shown("importBtn", Duration.ZERO) ? textOf("importBtn") : "", "");
            }
            pause(1000);
        }
        return null;
    }

    /**
     * "Import N valid" → POST /import/commit-today: every valid row becomes a Pending agency artiste AND is put on
     * today's list (AgencyUploadViewModel.kt:78). The toast ("Imported N · added N to today") can't be read on
     * Android 12+; true once the screen closes (it finishes on success; a failure keeps it open).
     */
    public boolean importValid(Duration timeout) {
        if (!tapId("importBtn")) return false;
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            pause(1000);
            if (!toolbarTitle().equalsIgnoreCase("Agency Upload") && !toolbarTitle().isEmpty()) return true;
        }
        return false;
    }

    private boolean waitTitleIgnoringCase(String title, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (toolbarTitle().equalsIgnoreCase(title)) return true;
            pause(500);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    private String currentPackage() {
        try {
            return String.valueOf(driver.getCurrentPackage());
        } catch (WebDriverException e) {
            return "?";
        }
    }

    private boolean inDocumentsUi() {
        return currentPackage().contains("documentsui");
    }

    private boolean inPermissionController() {
        return currentPackage().contains("permissioncontroller");
    }

    private boolean tapFileNamed(String fileName) {
        try {
            for (WebElement e : driver.findElements(textContains(fileName))) {
                if (!"android.widget.EditText".equals(e.getTagName())) {
                    e.click();
                    pause(1500);
                    return true;
                }
            }
        } catch (WebDriverException ignored) {
        }
        return false;
    }
}
