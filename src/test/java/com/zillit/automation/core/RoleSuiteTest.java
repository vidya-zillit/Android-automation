package com.zillit.automation.core;

import com.zillit.automation.pages.ToolsPage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Base for the Account Hub / AD module suites (Time Card, Payroll, Cost Report,
 * AD Dashboard, Supporting Artistes). Users are NOT static:
 *
 * <ul>
 *   <li>A suite declares the ROLE SLOTS it needs ({@link #slots()}), e.g.
 *       user1 = week owner, user2 = approver.</li>
 *   <li>Each slot is a device: user1 is the suite's primary device
 *       ({@code zillit.udid}); user2 / user3 come from {@code zillit.user2.udid} /
 *       {@code zillit.user3.udid} (env {@code ZILLIT_USER2_UDID} …).</li>
 *   <li>Whoever is logged in on a slot's device IS that slot's user: the suite
 *       reads the name / designation / admin flag from the app's Settings header
 *       and logs it. Two slots on the same person skip with the reason.</li>
 *   <li>The role itself (approver, accountant, AD with Posting, artiste …) is
 *       checked where the app shows it (e.g. the "Approval Queue" tile); a user
 *       who doesn't have it makes the case SKIP with what to set up — the web
 *       kits' SEED steps grant those rights, this repo has no web driver.</li>
 * </ul>
 *
 * Every slot works only inside {@code zillit.project} (default "Account Hub
 * Test"); a device on another project is switched to it, never tested elsewhere.
 */
public abstract class RoleSuiteTest extends BaseTest {

    /** A role slot the suite needs: id ("user1"…) and what that user must be. */
    public record Slot(String id, String role) {
    }

    private final Map<String, Phone> phones = new LinkedHashMap<>();
    private final Map<String, String> failedSlots = new LinkedHashMap<>();

    /** The role slots this suite uses, in order (user1 first). */
    protected abstract List<Slot> slots();

    @Override
    protected boolean relaunchBetweenTests() {
        return false;
    }

    @Override
    protected boolean requiresLoggedOutStart() {
        return false;
    }

    /** The QA project every module suite runs in. */
    protected String project() {
        String p = Config.get("zillit.project");
        return p.isEmpty() ? "Account Hub Test" : p;
    }

    protected Slot slot(String id) {
        return slots().stream().filter(s -> s.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(getClass().getSimpleName()
                        + " declares no slot '" + id + "'"));
    }

    /**
     * The device of {@code slotId}, inside the QA project, with its user read.
     * FAILS the calling case, saying why in plain words (user, 23 Nov: "never skip"; a case that needs a second
     * phone fails when only one is connected), when the slot has no device of its own, the project can't be
     * opened, nobody is logged in, or two slots are one person. The reason is kept, so later cases of the class
     * fail at once with the same words.
     */
    /** False when Appium has ended the slot's session or its UiAutomator2 instrumentation crashed; any other answer counts as alive. */
    private static boolean sessionAlive(Phone p) {
        try {
            p.driver.getCurrentPackage();
            return true;
        } catch (org.openqa.selenium.NoSuchSessionException e) {
            return false;
        } catch (RuntimeException e) {
            String m = String.valueOf(e.getMessage());
            return !(m.contains("instrumentation process is not running") || m.contains("socket hang up")
                    || m.contains("session is either terminated"));
        }
    }

    protected Phone phone(String slotId) {
        Slot s = slot(slotId);
        String failed = failedSlots.get(slotId);
        if (failed != null) Assertions.fail(failed);
        Phone p = phones.get(slotId);
        if (p != null) {
            if (sessionAlive(p)) return p;
            // 25 Nov 13:00 (Time Card Review): Appium ended user2's session after zillit.newCommandTimeout (900 s) without a
            // command while user1 and the web worked ~20 min; every later user2 case failed "couldn't open the Tools tab"
            // (NoSuchSessionException). The slot gets a new session, inside the project, with its user read again.
            System.out.println(">>> " + slotId + "'s Appium session was closed or its UiAutomator2 crashed: opening a new one");
            phones.remove(slotId);
            if (p.driver == driver) {
                // 25 Nov 13:52: the Nothing phone's Wi-Fi adb dropped for a moment and its UiAutomator2 instrumentation crashed
                // ("instrumentation process is not running"): user1's (the base) session is opened again too.
                try {
                    driver.quit();
                } catch (RuntimeException ignored) {
                }
                driver = DriverFactory.create();
            }
        }

        // A one-phone lane (zillit.laneSlot, ZILLIT_LANE_SLOT, 25 Nov): this run has only zillit.udid's phone, and it is that
        // slot's phone. Every other slot fails at once, so the run never opens the other lane's phone.
        String lane = Config.get("zillit.laneSlot");
        if (!lane.isBlank()) {
            if (!lane.equals(slotId)) {
                String why = "This one-phone lane has only " + lane + " (" + Config.get("zillit.udid") + "); " + slotId + " runs in the other lane";
                failedSlots.put(slotId, why);
                Assertions.fail(why);
            }
            p = new Phone(slotId, Config.get("zillit.udid"), driver);
            phones.put(slotId, p);
            if (!p.enterProject(project(), Duration.ofSeconds(120))) Assertions.fail(slotId + ": couldn't open the project '" + project() + "'");
            return p;
        }

        String udid = udidFor(slotId);
        if (!"user1".equals(slotId)) {
            String one = udidFor("user1");
            boolean none = udid == null || udid.isBlank();
            if (none || udid.equals(one)) {
                String why = "This case needs another Android phone for " + slotId + " (" + s.role() + ")"
                        + (none ? ": only one phone is set up for this run." : ": " + slotId + " is set to the same phone as user1 (" + udid + ").")
                        + " Connect a second phone logged in to " + project() + " as that user and set ZILLIT_"
                        + slotId.toUpperCase() + "_UDID=<its adb serial>.";
                failedSlots.put(slotId, why);
                Assertions.fail(why);
            }
        }
        p = "user1".equals(slotId)
                ? new Phone(slotId, udid == null ? "default" : udid, driver)
                : new Phone(slotId, udid, DriverFactory.create(udid, systemPortFor(slotId)));
        phones.put(slotId, p);

        if (!p.enterProject(project(), Duration.ofSeconds(120))) {
            String why = slotId + " on " + p.udid + ": couldn't open the project '" + project() + "'"
                    + (p.lastProjectTiles.isEmpty() ? " (not in this account's project list?)"
                    : " — the logged-in account's project list has only " + p.lastProjectTiles
                    + " (a different project). Log in on that phone with a member of " + project());
            failedSlots.put(slotId, why);
            Assertions.fail(why);
        }
        DeviceUser who = p.readIdentity();
        if (who == null) {
            String why = slotId + " on " + p.udid + ": couldn't read who is logged in (Settings header)";
            failedSlots.put(slotId, why);
            Assertions.fail(why);
        }
        for (Phone other : phones.values()) {
            if (other != p && other.who() != null && other.who().samePersonAs(who)) {
                String why = slotId + " and " + other.slot + " are the same user (" + who.name()
                        + "). Each slot needs a different user on its own device.";
                failedSlots.put(slotId, why);
                Assertions.fail(why);
            }
        }
        System.out.println(">>> " + getClass().getSimpleName() + " · " + slotId + " (" + s.role() + ") = " + who);
        p.goHome(project());
        return p;
    }

    /**
     * Cases that write app data (submit, approve, assign, log in, book …) run only
     * with {@code zillit.allowDataChanges=true} (env ZILLIT_ALLOW_DATA_CHANGES=true),
     * like the web / iOS kits' E2E_ALLOW_DATA_CHANGES. Read-only cases always run.
     */
    protected void requireDataChanges(String what) {
        // Never a skip (user, 23 Nov: "make sure no case is skipped or blocked"): without the flag the case FAILS, saying so.
        org.junit.jupiter.api.Assertions.assertTrue("true".equalsIgnoreCase(Config.get("zillit.allowDataChanges")),
                "Writes app data (" + what + ") and this run has data changes off — set ZILLIT_ALLOW_DATA_CHANGES=true to run it");
    }

    // ------------------------------------------------------------ web side

    /**
     * TRUE when every map in {@code o} that has both "before" and "after" has them equal, and there is at least one such
     * pair; FALSE when a pair differs; null when there is none to judge by.
     */
    private static Boolean unchangedResult(Object o) {
        if (o instanceof Map<?, ?> m) {
            Boolean mine = null;
            if (m.containsKey("before") && m.containsKey("after")) mine = java.util.Objects.equals(m.get("before"), m.get("after"));
            if (Boolean.FALSE.equals(mine)) return false;
            Boolean acc = mine;
            for (Object v : m.values()) {
                Boolean b = unchangedResult(v);
                if (Boolean.FALSE.equals(b)) return false;
                if (Boolean.TRUE.equals(b)) acc = true;
            }
            return acc;
        }
        if (o instanceof List<?> l) {
            Boolean acc = null;
            for (Object v : l) {
                Boolean b = unchangedResult(v);
                if (Boolean.FALSE.equals(b)) return false;
                if (Boolean.TRUE.equals(b)) acc = true;
            }
            return acc;
        }
        return null;
    }

    /**
     * Web logins (by person) that must not do this case's web steps, on top of user1 for steps naming user1. A case sets
     * it around a step that acts as whoever is logged in (e.g. Crew DOOD SEED2 issues the login's OWN deal: only Rudra's
     * logins may, never Aseries Mobiles' profile "c" whose own Issued deal it would pick up) and clears it after.
     */
    protected final java.util.Set<String> webNotAs = new java.util.HashSet<>();

    /** slot/tool pairs this class already relaunched for (openTool relaunches at most once each). */
    private final java.util.Set<String> relaunchedFor = new java.util.HashSet<>();

    /** Set once this suite's SEED has run its web steps (role checks then FAIL instead of skipping). */
    protected boolean seeded;

    /**
     * Runs web steps (accountant / admin side) for this suite — see {@link WebSteps}. FAILS the
     * case, with the web's words, when a step can't be done. {@code kit} is the ios-e2e folder.
     */
    protected List<Object> web(String kit, String label, WebSteps.Step... steps) {
        // SEED cache (parent session, 25 Nov: no phone may sit idle while a SEED re-checks the web for minutes): a SEED web
        // call identical to one made under 2 h ago whose result changed nothing (every before / after pair equal) isn't
        // made again; its result is reused, "from cache (HH:MM)". A call that changed something, or whose result has no
        // before / after to judge by, always runs.
        boolean seedCall = label != null && label.startsWith("SEED");
        String cacheKey = seedCall ? Integer.toHexString((kit + "|" + label + "|" + java.util.Arrays.toString(steps)).hashCode()) : null;
        if (seedCall) {
            Object hit = KitState.read("android-seed-cache").get(cacheKey);
            if (hit instanceof Map<?, ?> m && m.get("at") instanceof String at && m.get("results") instanceof List<?> res) {
                try {
                    java.time.Instant t = java.time.Instant.parse(at);
                    if (java.time.Duration.between(t, java.time.Instant.now()).toMinutes() < 120) {
                        System.out.println(">>> web (" + kit + ") · " + label + ": from cache ("
                                + java.time.LocalTime.ofInstant(t, java.time.ZoneId.systemDefault()).withNano(0).withSecond(0) + "), nothing to change then");
                        return new java.util.ArrayList<>(res);
                    }
                } catch (RuntimeException ignored) {
                    // an unreadable entry: run the web steps
                }
            }
        }
        // A step whose arguments name user1 acts on user1's own records: user1's own web login (web-3, Nothing Phone) must
        // not do it (parent session, 25 Nov).
        Phone u1 = phones.get("user1");
        String u1Name = u1 == null ? "" : u1.who().name();
        WebSteps.NOT_AS.get().clear();
        if (!u1Name.isBlank() && java.util.Arrays.toString(steps).contains(u1Name)) WebSteps.NOT_AS.get().add(u1Name);
        WebSteps.NOT_AS.get().addAll(webNotAs);
        List<Object> out;
        try {
            out = WebSteps.run(kit, label, steps);
        } finally {
            WebSteps.NOT_AS.get().clear();
        }
        if (seedCall) {
            Boolean same = unchangedResult(out);
            if (Boolean.TRUE.equals(same)) {
                Map<String, Object> e = new java.util.LinkedHashMap<>();
                e.put("at", java.time.Instant.now().toString());
                e.put("label", label);
                e.put("results", out);
                KitState.patch("android-seed-cache", Map.of(cacheKey, e));
            }
        }
        // The devices sat idle while the web worked (up to minutes): any that locked meanwhile is handed to the
        // person now (AppLock: asked through QA Agents, then waited for), before the case touches it again.
        for (Phone p : phones.values()) p.waitIfLocked();
        checkViewingGivenLive(label, steps, out);
        return out;
    }

    // ------------------------------------------------------------ tools in real time

    /**
     * Soft failures of this case (user, 23 Nov: "if you are not seeing tools in real time after giving the user the
     * viewing rights, its a bug"): collected while the case goes on, failed together when it ends.
     */
    protected final List<String> softFailures = new java.util.ArrayList<>();

    @org.junit.jupiter.api.AfterEach
    void failOnSoftFailures() {
        if (softFailures.isEmpty()) return;
        List<String> f = new java.util.ArrayList<>(softFailures);
        softFailures.clear();
        Assertions.fail(String.join(" | ", f));
    }

    /** The app's Tools-row names of this kit's tool (search terms for the live check). */
    protected String[] liveToolNames() {
        String c = getClass().getSimpleName();
        if (c.startsWith("Timecard")) return com.zillit.automation.pages.TimecardPage.TOOL_NAMES;
        if (c.startsWith("Payroll")) return com.zillit.automation.pages.PayrollPage.TOOL_NAMES;
        if (c.startsWith("CostReport")) return com.zillit.automation.pages.CostReportPage.TOOL_NAMES;
        if (c.startsWith("AdDashboard")) return com.zillit.automation.pages.AdDashboardPage.TOOL_NAMES;
        if (c.startsWith("SupportingArtistes")) return com.zillit.automation.pages.SaPortalPage.TOOL_NAMES;
        if (c.startsWith("PettyCash")) return com.zillit.automation.pages.PettyCashPage.TOOL_NAMES;
        if (c.startsWith("ExpenseCards")) return com.zillit.automation.pages.ExpenseCardsPage.TOOL_NAMES;
        if (c.startsWith("PurchaseOrder") || c.startsWith("Invoices") || c.startsWith("AccountHub")) {
            return com.zillit.automation.pages.PurchaseOrderPage.TOOL_NAMES; // Invoices and Vendors live in Purchase Order
        }
        if (c.startsWith("DealMemo")) return com.zillit.automation.pages.DealMemoPage.TOOL_NAMES;
        if (c.startsWith("TalentDeals")) return com.zillit.automation.pages.TalentDealsPage.TOOL_NAMES;
        if (c.startsWith("CrewDood")) return com.zillit.automation.pages.CrewDoodPage.TOOL_NAMES;
        if (c.startsWith("AssetRegister")) return com.zillit.automation.pages.AssetRegisterPage.TOOL_NAMES;
        return new String[0];
    }

    /**
     * After web steps: for every user whose Viewing went from off to on ({before.Viewing false → after.Viewing true}:
     * ensureViewing's {before, after}, rights.mjs's [{who, tools, before, after}]), that user's phone must list the tool
     * in Tools within ~30 s WITHOUT an app restart. Not listed: a soft failure naming it an app bug; the case goes on.
     */
    @SuppressWarnings("unchecked")
    private void checkViewingGivenLive(String label, WebSteps.Step[] steps, List<Object> results) {
        for (int i = 0; i < results.size() && i < steps.length; i++) {
            Map<String, Object> stepPerson = null;
            for (Object a : steps[i].args()) {
                if (a instanceof Map<?, ?> m && m.get("name") != null) { stepPerson = (Map<String, Object>) m; break; }
            }
            List<Object[]> given = new java.util.ArrayList<>();
            collectViewingGiven(results.get(i), stepPerson, given);
            for (Object[] g : given) {
                String name = String.valueOf(((Map<String, Object>) g[0]).get("name"));
                Phone p = phones.values().stream().filter(x -> x.who() != null && x.who().name().equalsIgnoreCase(name)).findFirst().orElse(null);
                if (p == null) continue; // that user isn't on a phone in this run
                String[] names = g[1] instanceof List<?> l && !l.isEmpty() ? l.stream().map(String::valueOf).toArray(String[]::new) : liveToolNames();
                if (names.length == 0) continue;
                long t0 = System.currentTimeMillis();
                boolean listed = toolListedLive(p, names, Duration.ofSeconds(30));
                long secs = (System.currentTimeMillis() - t0) / 1000;
                if (listed) {
                    System.out.println(">>> " + p.slot + " (" + name + "): " + names[0] + " listed in Tools live after Viewing was given (" + secs + " s, no restart)");
                } else {
                    String msg = names[0] + " didn't show in " + p.slot + " (" + name + ")'s Film Tools in real time after Viewing was given ("
                            + label + "; waited " + secs + " s, no restart): app bug";
                    System.out.println("!!! " + msg);
                    softFailures.add(msg);
                }
            }
        }
    }

    /** Finds {before.Viewing false, after.Viewing true} nodes: [who, tools] (who = the node's own, else the step's person). */
    @SuppressWarnings("unchecked")
    private static void collectViewingGiven(Object node, Map<String, Object> stepPerson, List<Object[]> out) {
        if (node instanceof List<?> l) {
            for (Object o : l) collectViewingGiven(o, stepPerson, out);
        } else if (node instanceof Map<?, ?> m) {
            Object b = m.get("before");
            Object a = m.get("after");
            if (b instanceof Map<?, ?> bm && a instanceof Map<?, ?> am
                    && Boolean.FALSE.equals(bm.get("Viewing")) && Boolean.TRUE.equals(am.get("Viewing"))) {
                Object who = m.get("who") instanceof Map<?, ?> w ? w : stepPerson;
                if (who != null) out.add(new Object[]{who, m.get("tools")});
                return;
            }
            for (Object v : m.values()) collectViewingGiven(v, stepPerson, out);
        }
    }

    /**
     * Is one of {@code names} listed in the phone's Tools tab within {@code max}, without relaunching the app? Back
     * presses to the home tabs, the Tools tab, its search; polled every ~3 s.
     */
    protected boolean toolListedLive(Phone p, String[] names, Duration max) {
        long deadline = System.currentTimeMillis() + max.toMillis();
        do {
            for (int i = 0; i < 5 && !p.onBottomNav(); i++) {
                try {
                    p.driver.navigate().back();
                } catch (org.openqa.selenium.WebDriverException ignored) {
                }
                pause(700);
            }
            ToolsPage tools = new ToolsPage(p.driver);
            if (tools.openToolsTab() && tools.isLoaded(Duration.ofSeconds(8))) {
                for (String n : names) {
                    tools.searchTools(n);
                    try {
                        if (!p.driver.findElements(io.appium.java_client.AppiumBy.androidUIAutomator(
                                "new UiSelector().className(\"android.widget.TextView\").textMatches(\"(?i)"
                                        + java.util.regex.Pattern.quote(n).replace("\"", "\\\"") + "\")")).isEmpty()) {
                            tools.clearSearch();
                            return true;
                        }
                    } catch (org.openqa.selenium.WebDriverException ignored) {
                    }
                }
                tools.clearSearch();
            }
            pause(3000);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * The kit's "ensureViewing" web step for each slot whose user isn't a project admin. A project admin already has every
     * tool right, and their Permission grid row is locked, so no Viewing step is needed for them
     * (zillit_web/e2e/ah-shared.js adminOr; parent session, 24 Nov). Each admin left out is logged.
     */
    protected WebSteps.Step[] viewingForNonAdmins(String... slots) {
        List<WebSteps.Step> out = new java.util.ArrayList<>();
        for (String s : slots) {
            DeviceUser u = phone(s).who();
            if (u != null && u.admin()) {
                System.out.println(">>> " + s + " (" + u.name() + ") is a project admin: every tool right already, no Viewing step");
            } else {
                out.add(WebSteps.step("ensureViewing", person(s)));
            }
        }
        return out.toArray(new WebSteps.Step[0]);
    }

    /** {name, designation} of the slot's user, for the web steps. */
    protected Map<String, Object> person(String slotId) {
        return WebSteps.person(phone(slotId).who());
    }

    /**
     * A role the case needs (approver, Posting, …). After SEED set it on the web, a missing role
     * is a FAILURE; before (no ZILLIT_ALLOW_DATA_CHANGES, so no SEED) the case skips and says so.
     */
    protected void requireRole(boolean ok, String what) {
        if (seeded) {
            org.junit.jupiter.api.Assertions.assertTrue(ok, what + " — SEED set it on the web, but the app doesn't show it");
        } else {
            // Never a skip: SEED couldn't set it (data changes off, or the web login can't), so the case FAILS, saying so.
            org.junit.jupiter.api.Assertions.assertTrue(ok, what + " — SEED couldn't set it on the web (it needs ZILLIT_ALLOW_DATA_CHANGES=true and a "
                    + "web login that is a project admin / accountant in ZILLIT_WEB_PROFILE)");
        }
    }

    /** True when the slot has (or can get) a device — lets a case pick a one-device fallback. */
    protected boolean slotConfigured(String slotId) {
        if ("user1".equals(slotId)) return true;
        String u = udidFor(slotId);
        return u != null && !u.isBlank();
    }

    private String udidFor(String slotId) {
        if ("user1".equals(slotId)) {
            String u = Config.get("zillit.user1.udid");
            return u.isEmpty() ? (Config.has("zillit.udid") ? Config.get("zillit.udid") : null) : u;
        }
        String u = Config.get("zillit." + slotId + ".udid");
        return u.isEmpty() ? null : u;
    }

    private static int systemPortFor(String slotId) {
        // Distinct UiAutomator2 bridge ports per concurrent session (8200 = user1's default).
        return switch (slotId) {
            case "user2" -> 8210;
            case "user3" -> 8220;
            default -> 8230;
        };
    }

    /**
     * Opens a Tools-tab module on the slot's device. {@code names} are the row
     * labels to try (server label first, the app's fallback next). Returns the
     * label opened, or SKIPS when none is listed (the tool's Viewing right hides it).
     */
    protected String openTool(Phone p, String... names) {
        boolean home = p.goHome(project());
        ToolsPage tools = new ToolsPage(p.driver);
        if (!tools.openToolsTab()) {
            // 25 Nov: Time Card Review failed "user2: couldn't open the Tools tab" with nothing else to go on. Say where it was.
            String where;
            try {
                where = p.driver.getCurrentPackage() + "/" + p.driver.currentActivity() + " · texts "
                        + p.driver.findElements(io.appium.java_client.AppiumBy.xpath("//*[@text!='']")).stream().limit(12)
                        .map(e -> e.getText()).toList();
            } catch (RuntimeException e) {
                where = "unreadable (" + e.getClass().getSimpleName() + ")";
            }
            Assertions.fail(p.slot + ": couldn't open the Tools tab (goHome(\"" + project() + "\") " + (home ? "ok" : "FAILED")
                    + "; on screen: " + where + ").");
        }
        Assertions.assertTrue(tools.isLoaded(Duration.ofSeconds(15)), p.slot + ": the Tools list didn't load.");
        for (int attempt = 0; attempt < 2; attempt++) {
            for (String name : names) {
                tools.searchTools(name);
                // openModule matches a row TextView only (isModuleListed also matches the search box's own text).
                if (tools.openModule(name)) {
                    p.dismissPermissionPrompts();
                    return name;
                }
            }
            // A right SEED just gave on the web can take a relaunch to reach the app: relaunch once per tool and slot in
            // the class. Without SEED a relaunch can't help (and shows Zillit's lock): fail at once, saying why.
            if (attempt == 0 && seeded && relaunchedFor.add(p.slot + "/" + names[0])) {
                System.out.println(">>> " + p.slot + ": no Tools row " + String.join(" / ", names) + " — relaunching once");
                p.relaunch();
                p.enterProject(project(), Duration.ofSeconds(90));
                tools = new ToolsPage(p.driver);
                if (!tools.openToolsTab() || !tools.isLoaded(Duration.ofSeconds(15))) break;
            } else {
                break; // no relaunch: a second search finds nothing new
            }
        }
        requireRole(false, p.slot + " (" + (p.who() == null ? "?" : p.who().name()) + "): "
                + (tools.listedButClosed
                ? "the Tools row " + String.join(" / ", names) + " is listed but tapping it doesn't open the tool — this user lacks its Viewing right"
                : "no Tools row " + String.join(" / ", names) + " — the tool is disabled for the project or this user lacks its Viewing right"));
        return null;
    }

    /**
     * The first of {@code slots} whose Tools list has the row {@code tool} (exact name, any case), with its Tools list left
     * searched for it, or null when none has it. {@code seen} gets what each slot's list showed. This is for a tool whose
     * Viewing the web Permission grid can't give: Account Hub has no grid column (iOS IAH-01, 23 Nov). The case uses
     * whichever connected user has the row and says which.
     */
    protected Phone phoneWithToolRow(String tool, List<String> seen, String... slots) {
        for (String slot : slots) {
            Phone p = phone(slot);
            p.goHome(project());
            ToolsPage t = new ToolsPage(p.driver);
            if (!t.openToolsTab() || !t.isLoaded(Duration.ofSeconds(15))) {
                seen.add(slot + " (" + p.who().name() + "): the Tools list didn't load");
                continue;
            }
            t.searchTools(tool);
            List<String> names = t.toolNames();
            if (names.stream().anyMatch(n -> n.trim().equalsIgnoreCase(tool))) {
                System.out.println(">>> Tools row " + tool + ": " + slot + " (" + p.who().name() + ") has it" + (seen.isEmpty() ? "" : " · " + seen));
                return p;
            }
            seen.add(slot + " (" + p.who().name() + "): no row (" + names + ")");
        }
        return null;
    }

    @AfterAll
    void quitExtraDevices() {
        for (Phone p : phones.values()) {
            if (p.driver != driver) p.quit();
        }
    }

    @Override
    void captureDiagnostics(String status, String cls, String method, String displayName) {
        super.captureDiagnostics(status, cls, method, displayName);
        for (Phone p : phones.values()) {
            if (p.driver != driver) p.screenshot(status + "__" + cls + "__" + method + "__" + p.slot);
        }
    }
}
