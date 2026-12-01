package com.zillit.automation.tests;

import com.zillit.automation.core.KitState;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.WebSteps;
import com.zillit.automation.pages.PettyCashPage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.zillit.automation.core.WebSteps.step;
import static com.zillit.automation.pages.PettyCashPage.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tools → PETTY CASH EXPENSES, floats — the iOS kit's a1-floats (SEED, IPC-01 … IPC-07) and the web
 * kit's PCE-00 … PCE-07 for what Android has. First class of the chain (see {@link PettyCashBaseTest}).
 *
 * <p>Roles (as on iOS): user1 = crew (requests the floats); user2 = approver, petty cash level 1 of
 * user1's department. SEED (web, kept as on iOS): user1's Petty Cash Viewing, the kit's switches
 * (both overrides on, "Require Coordinator Coding" and "Senior Sign-off Required" off) and user1's
 * department (read from the Float Request form) → level 1 = user2. As the precondition (user, 21–22
 * Nov), user1's earlier-run floats with "e2e" in the purpose are cleared so the run starts clean:
 * still Awaiting Approval → user2 rejects them on the device ("e2e Android cleanup NNNN"); from
 * Approved on → closed / settled on the web. Other floats are left alone.
 *
 * <p>Data (web / iOS decisions): each run requests a new 50 float (Run of Show), approved by user2,
 * Ready to Collect and Collected on the web; a second 20 float is rejected by user2 and stays
 * Rejected. Floats can't be deleted (no delete / withdraw on Android either). Writes need
 * ZILLIT_ALLOW_DATA_CHANGES=true; the web steps need ZILLIT_WEB_PROFILE.
 *
 * <p>The tool's full spec (user, 22 Nov): APC-08 a float overridden on the web (a 10 float the web then
 * closes: Ready to Collect → Collected → full cash return), APC-09 float capping (flat £40, then weekly
 * salary ×1 / £30 with no deal) set on the web for the run and put back as recorded. Android only WARNS
 * under the amount and the server doesn't enforce the cap (FloatRequestFormActivity.kt:703-752,
 * data/model/RequestCap.kt), so an over-cap request the phone sends FAILS the case and is rejected by user2
 * as cleanup ("e2e Android cleanup NNNN").
 *
 * <p>Not on Android: Active Floats / Top-Ups / History / Payment Routing from the Tools tile (only
 * via a cash push notification, never used), Ready to Collect / Collected (web steps here). Android
 * differences: the float form checks the purpose before the collect date; leaving with input asks
 * "Save this float request?" whose Save SUBMITS (the suite only taps Discard); float Approve has no
 * confirmation; the reject reason is an inline panel ("Confirm Rejection").
 */
@Order(110)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PettyCashA1FloatsTest extends PettyCashBaseTest {

    /** Float statuses the precondition settles on the web (post-approval, still open). */
    private static final Set<String> SETTLE = Set.of("Approved", "Ready to Collect", "Collected", "Active", "Spending",
            "Spent", "Pending Return");

    @Override
    protected boolean inheritsSeed() {
        return false;
    }

    // ------------------------------------------------------------------ SEED (web)

    @Test
    @Order(0)
    @DisplayName("SEED · On the web: user1 gets Petty Cash Viewing; overrides on, coding and senior sign-off off; user1's department's petty cash level 1 = user2 (kept); user1's earlier kit floats: awaiting approval → user2 rejects them (\"e2e Android cleanup …\"), from Approved on → settled on the web")
    void seed() {
        requireDataChanges("gives user1 Petty Cash Viewing, sets the Petty Cash switches and user1's department's level 1 "
                + "on the web; user2 rejects user1's earlier kit floats still awaiting approval and the web settles the open ones");
        String run = startRun();
        Phone crew = phone("user1");
        Phone appr = phone("user2");
        System.out.println(">>> Petty Cash run " + run + " · user1 = " + crew.who() + " · user2 = " + appr.who());

        List<Object> r1 = webSteps("SEED rights + switches", step("ensureViewing", person("user1")), step("setKitSwitches"));
        Map<String, Object> rights = map(r1.get(0));
        Map<String, Object> switches = map(r1.get(1));
        System.out.println(">>> user1 rights " + rights + " · switches " + switches);
        assertTrue(Boolean.TRUE.equals(map(rights.get("after")).get("Viewing")),
                "user1 has no Viewing on Petty Cash Expenses after the web step: " + rights);

        // user1's own Float Request list: kit floats ("e2e …" purposes) earlier runs left open.
        PettyCashPage pc = landingWithRetry(crew);
        assertTrue(pc.openCategory(PETTY_CASH) && pc.openSection(FLOAT_REQUEST) && pc.waitList(Duration.ofSeconds(30)),
                "user1's Float Request should open. Screen: " + pc.describeScreen());
        pc.search("e2e");
        List<Map<String, String>> kitFloats = pc.floatRows(true);
        List<String> settle = new ArrayList<>();
        List<String> waiting = new ArrayList<>();
        for (Map<String, String> f : kitFloats) {
            if (SETTLE.contains(f.get("tvStatus"))) settle.add(f.get("ref"));
            else if ("Awaiting Approval".equals(f.get("tvStatus"))) waiting.add(f.get("ref"));
        }
        System.out.println(">>> user1's kit-like floats: " + kitFloats.size() + " · open " + settle + " · awaiting approval " + waiting);
        // The list's search also matches name / department / cost code: only floats whose PURPOSE holds "e2e" are touched.
        List<String> notKit = new ArrayList<>();
        for (String ref : new ArrayList<>(settle)) {
            if (!purposeHasE2e(crew, ref)) {
                settle.remove(ref);
                notKit.add(ref);
            }
        }
        if (!notKit.isEmpty()) System.out.println(">>> left alone (no \"e2e\" in the purpose): " + notKit);
        // An open kit float left by a run that failed before closing it blocks "New Float" (24 Nov: PC-0012), and the form
        // is where user1's department is read: those floats are settled on the web first.
        Map<String, Object> settledFirst = Map.of();
        if (!settle.isEmpty()) {
            settledFirst = map(webSteps("SEED earlier floats (first)", WebSteps.from(MJS, "settleEarlierFloats", settle, person("user1"))).get(0));
            System.out.println(">>> earlier open floats settled on the web first: " + settledFirst);
            if (ok(settledFirst)) settle = new ArrayList<>();
        }
        pc = floatList(crew);

        // user1's department, from the form (as iOS reads it from the New Float form); Cancel sends nothing. When the form
        // is still blocked, the department an earlier run read is used.
        String dept = "";
        if (pc.openNewFloat()) {
            dept = pc.formDepartment();
            pc.cancelFloatForm();
        } else {
            Object prev = map(KitState.read(STATE).get("seed")).get("dept");
            dept = prev == null ? "" : String.valueOf(prev);
            System.out.println(">>> \"New Float\" didn't open (" + pc.describeScreen() + "): using the department an earlier run read: '" + dept + "'");
        }
        assertFalse(dept.isEmpty(), "Couldn't read user1's department from the Float Request form, and no earlier run recorded it. Screen: " + pc.describeScreen());
        chainPut("dept", dept);

        Map<String, Object> levels = map(webSteps("SEED levels", step("setCashLevels", dept, List.of(person("user2")))).get(0));
        System.out.println(">>> " + dept + " petty cash levels " + levels);
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("run", run);
        record.put("user1", crew.who().name());
        record.put("user2", appr.who().name());
        record.put("dept", dept);
        record.put("rightsBefore", rights.get("before"));
        record.put("switchesBefore", switches.get("before"));
        record.put("levelsBefore", levels.get("before"));
        record.put("kept", "user1's Viewing, the switches and the level stay (as on iOS: nothing is put back)");
        record.put("earlierFloatsToSettle", settle);
        record.put("earlierFloatsAwaitingApproval", waiting);
        record.put("leftAloneNotKit", notKit);
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("seed", record);
        KitState.patch(STATE, patch);
        assertTrue(String.valueOf(levels.get("saved")).matches("(?is).*(saved successfully|builder closed).*"),
                "The petty cash levels were not saved: " + levels.get("saved"));
        seeded = true;
        chainPut("seeded", true);

        // Precondition (user, 21–22 Nov): earlier kit floats still awaiting approval are rejected by user2 on the
        // device (now level 1 of user1's department); those from Approved on are closed / settled on the web.
        String cleanup = "e2e Android cleanup " + run;
        Map<String, String> rejected = new LinkedHashMap<>();
        for (String ref : waiting) rejected.put(ref, rejectEarlierFloat(ref, cleanup));
        System.out.println(">>> earlier floats awaiting approval → user2: " + rejected);
        record.put("rejectedByUser2", rejected);
        Map<String, Object> settled = map(webSteps("SEED earlier floats",
                WebSteps.from(MJS, "settleEarlierFloats", settle, person("user1"))).get(0));
        System.out.println(">>> earlier floats settled on the web: " + settled);
        record.put("settled", settled);
        patch.put("seed", record);
        KitState.patch(STATE, patch);
        List<String> notRejected = rejected.entrySet().stream()
                .filter(e -> !e.getValue().startsWith("rejected") && !e.getValue().startsWith("left: purpose"))
                .map(e -> "#" + e.getKey() + " " + e.getValue()).toList();
        assertTrue(notRejected.isEmpty(), "user2 couldn't reject user1's earlier kit floats: " + notRejected);
        assertTrue(ok(settled), "user1's earlier open floats weren't all settled on the web: " + settled.get("floats"));
    }

    /** Does user1's float {@code ref} carry "e2e" in its purpose (Float detail header)? */
    private boolean purposeHasE2e(Phone crew, String ref) {
        PettyCashPage pc = floatList(crew);
        if (pc.floatRow(ref) == null || !pc.openFloat(ref)) return false;
        String name = crew.who().name().toLowerCase(Locale.ROOT);
        return pc.floatDetailTexts().stream().map(t -> t.toLowerCase(Locale.ROOT))
                .anyMatch(t -> t.contains("e2e") && !t.equals(name));
    }

    /**
     * user2: Approval Queue → Float Requests → an earlier run's float of user1 → (its PURPOSE must hold "e2e")
     * → Reject → {@code reason} → Confirm Rejection. Returns "rejected", "left: purpose …", or what stopped it.
     */
    private String rejectEarlierFloat(String ref, String reason) {
        String title = "#" + ref + " — Float Request";
        PettyCashPage ap = openInQueue(ref, true);
        if (!ap.isFloatApproval(ref, Duration.ofSeconds(20))) return "didn't open: " + ap.describeScreen();
        String purpose = ap.floatApprovalPurpose();
        if (!purpose.toLowerCase(Locale.ROOT).contains("e2e")) {
            ap.toolbarBack();
            return "left: purpose \"" + purpose + "\"";
        }
        List<String> actions = ap.actions();
        if (!actions.contains("Reject")) return "no Reject for user2 (actions " + actions + ")";
        if (!ap.openRejectPanel()) return "no reason panel";
        ap.confirmRejection(reason);
        return ap.waitLeft(title, Duration.ofSeconds(20)) ? "rejected (\"" + purpose + "\")" : "still open after Confirm Rejection: " + ap.describeScreen();
    }

    // ------------------------------------------------------------------ users + screens

    @Test
    @Order(1)
    @DisplayName("APC-00 · Who the slots are: user1 (crew) and user2 (approver) read from each device's Settings — two different users; user1's department from the Float Request form")
    void users() {
        Phone crew = phone("user1");
        Phone appr = phone("user2");
        String dept = str("dept");
        if (dept.isEmpty() || !seeded) {
            PettyCashPage pc = floatList(crew);
            if (pc.openNewFloat()) {
                dept = pc.formDepartment();
                pc.cancelFloatForm();
            }
        }
        System.out.println(">>> user1 = " + crew.who() + " · department " + dept + " · user2 = " + appr.who());
        assertFalse(crew.who().samePersonAs(appr.who()), "user1 and user2 must be different users");
        assertFalse(dept.isEmpty(), "user1's department should show on the Float Request form (\"Department *\")");
        if (crew.who().admin() && crew.who().designation().matches("(?i).*(production accountant|financial controller).*")) {
            System.out.println("!!! user1 is a Production accountant / Financial controller AND admin — the web kit's C must be crew");
        }
    }

    @Test
    @Order(2)
    @DisplayName("APC-01 · The screens: user1's \"Petty Cash\" / \"Out of Pocket\" tiles, the four Petty Cash sections and the two Out of Pocket ones; user2's \"Approval Queue\" with \"Float Requests\" / \"Receipt Batches\"")
    void screens() {
        Phone c = phone("user1");
        PettyCashPage pc = landing(c);
        List<String> hub = pc.landingTexts();
        System.out.println(">>> user1 landing: " + hub);
        assertTrue(hub.contains(PETTY_CASH) && hub.contains(PETTY_CASH_SUB), "\"Petty Cash\" / \"" + PETTY_CASH_SUB + "\" expected: " + hub);
        assertTrue(hub.contains(OOP) && hub.contains(OOP_SUB), "\"Out of Pocket\" / \"" + OOP_SUB + "\" expected: " + hub);
        assertFalse(hub.contains(HISTORY), "History is accountant-only and never offered from the Tools tile: " + hub);
        if (hub.contains(QUEUE)) System.out.println(">>> user1 also has \"Approval Queue\" (approves somewhere, or a Production accountant)");

        assertTrue(pc.openCategory(PETTY_CASH), "\"Petty Cash\" should open its sections. Screen: " + pc.describeScreen());
        List<String> menu = pc.sectionTexts();
        System.out.println(">>> user1 Petty Cash: " + menu);
        assertEquals(PC_SECTIONS, menu.stream().filter(PC_SECTIONS::contains).toList(),
                "Petty Cash sections, in order: " + menu);
        List<String> soft = new ArrayList<>();
        SECTION_SUBTITLES.forEach((label, sub) -> {
            if (!menu.contains(sub)) soft.add("subtitle \"" + sub + "\" of " + label + " missing");
        });
        assertFalse(menu.contains(ACTIVE_FLOATS) || menu.contains(TOP_UPS), "No accountant sections from the Tools tile: " + menu);
        screenshot("petty-cash-menu");
        pc.toolbarBack();
        assertTrue(pc.isLanding(Duration.ofSeconds(10)), "Back should return to the landing. Screen: " + pc.describeScreen());
        assertTrue(pc.openCategory(OOP), "\"Out of Pocket\" should open its sections. Screen: " + pc.describeScreen());
        List<String> oop = pc.sectionTexts();
        System.out.println(">>> user1 Out of Pocket: " + oop);
        assertEquals(OOP_SECTIONS, oop.stream().filter(OOP_SECTIONS::contains).toList(), "Out of Pocket sections: " + oop);

        Phone a = phone("user2");
        PettyCashPage ap = landing(a);
        List<String> ahub = ap.landingTexts();
        System.out.println(">>> user2 landing: " + ahub);
        requireRole(ahub.contains(QUEUE), a.who().name() + " has no \"Approval Queue\" tile — SEED makes user2 petty cash level 1 of user1's department");
        if (!ahub.contains(QUEUE_SUB)) soft.add("\"" + QUEUE_SUB + "\" under Approval Queue missing");
        assertTrue(ap.openApprovalQueue(), "The Approval Queue should open. Screen: " + ap.describeScreen());
        assertTrue(ap.hasText(FLOAT_REQUESTS_TAB, Duration.ofSeconds(5)) && ap.hasText(RECEIPT_BATCHES_TAB, Duration.ofSeconds(2)),
                "Tabs \"Float Requests\" / \"Receipt Batches\" expected. Screen: " + ap.describeScreen());
        System.out.println(">>> user2 queue banner: " + ap.textOf("tvBanner"));
        assertSoft(soft);
    }

    // ------------------------------------------------------------------ the float form

    @Test
    @Order(3)
    @DisplayName("APC-02 · The float form checks, one message at a time: \"Requested Amount must be greater than 0.\", \"Please select how long you need the float.\", \"Please provide a purpose or justification.\", \"Collection date is required.\"; past days off; Back → \"Save this float request?\" → Discard; nothing sent")
    void floatFormChecks() {
        requireDataChanges("opens the float form and leaves it with Discard (nothing is sent)");
        requireRunStarted();
        Phone p = phone("user1");
        String checkPurpose = "e2e Android float check " + run();
        PettyCashPage pc = floatList(p);
        assertTrue(pc.openNewFloat(), "\"New Float\" should open the form. Screen: " + pc.describeScreen());
        String currency = pc.waitFloatCurrency(Duration.ofSeconds(15));
        List<String> labels = pc.floatFormLabels();
        boolean amountReq = labels.contains("Requested Amount *");
        boolean howLongReq = labels.contains("How long *");
        boolean purposeReq = labels.contains("Purpose/Reason *");
        boolean dateReq = labels.contains("Collect Date *");
        boolean noCurrency = currency.isEmpty();
        System.out.println(">>> form: currency '" + currency + "' · required amount=" + amountReq + " howLong=" + howLongReq
                + " purpose=" + purposeReq + " collectDate=" + dateReq);
        Map<String, String> said = new LinkedHashMap<>();
        // Every Submit below leaves a required field empty, so the form can only answer with a message.
        if (amountReq || noCurrency || howLongReq || purposeReq || dateReq) {
            pc.tapSubmitFloat();
            said.put("empty", pc.floatFormError());
        }
        pc.typeFloatAmount("0");
        pc.tapSubmitFloat();
        said.put("0", pc.floatFormError());
        pc.typeFloatAmount("20");
        if (noCurrency || howLongReq || purposeReq || dateReq) {
            pc.tapSubmitFloat();
            said.put("20", pc.floatFormError());
        }
        if (said.getOrDefault("20", "").equals(ERR_CURRENCY)) {
            System.out.println("!!! FINDING: no default currency on the float form — picking GBP");
            pc.pickCurrency("tvFloatCurrency", "GBP");
            noCurrency = pc.waitFloatCurrency(Duration.ofSeconds(5)).isEmpty();
            if (noCurrency || howLongReq || purposeReq || dateReq) {
                pc.tapSubmitFloat();
                said.put("20 + currency", pc.floatFormError());
            }
        }
        assertTrue(pc.pickHowLong("Run of Show"), "HOW LONG should offer \"Run of Show\"");
        if (noCurrency || purposeReq || dateReq) {
            pc.tapSubmitFloat();
            said.put("run of show", pc.floatFormError());
        }
        pc.typePurpose(checkPurpose);
        if (noCurrency || dateReq) {
            pc.tapSubmitFloat();
            said.put("purpose", pc.floatFormError());
        } else {
            System.out.println("!!! Collect Date isn't required here (Forms Configuration): the last check is left out so nothing is sent");
        }
        Boolean pastOff = pc.collectPickerYesterdayOff();
        screenshot("petty-cash-float-checks");
        String prompt = pc.backFromFloatFormDiscarding();
        boolean closed = !pc.isFloatForm(Duration.ofSeconds(2));
        System.out.println(">>> float form said " + said + " · yesterday disabled=" + pastOff + " · back → '" + prompt + "'");
        assertTrue(closed, "Discard should leave the form. Screen: " + pc.describeScreen());

        pc = floatList(p);
        pc.search(checkPurpose);
        List<String> sent = pc.floatRows(false).stream().map(m -> m.get("tvDeptRef")).toList();
        assertEquals(List.of(), sent, "A float was sent by the checks (\"" + checkPurpose + "\")");

        List<String> soft = new ArrayList<>();
        if (amountReq && said.containsKey("empty") && !ERR_AMOUNT.equals(said.get("empty"))) soft.add("empty → \"" + said.get("empty") + "\"");
        if (!ERR_AMOUNT.equals(said.get("0"))) soft.add("amount 0 → \"" + said.get("0") + "\"");
        String howLongSaid = said.containsKey("20 + currency") ? said.get("20 + currency") : said.get("20");
        if (howLongReq && !ERR_HOW_LONG.equals(howLongSaid)) soft.add("no how long → \"" + howLongSaid + "\"");
        if (purposeReq && !ERR_PURPOSE.equals(said.get("run of show"))) soft.add("no purpose → \"" + said.get("run of show") + "\"");
        if (dateReq && !ERR_COLLECT.equals(said.get("purpose"))) soft.add("no collect date → \"" + said.get("purpose") + "\"");
        if (Boolean.FALSE.equals(pastOff)) soft.add("yesterday can be picked as the collect date");
        if (!SAVE_FLOAT_PROMPT.equals(prompt)) soft.add("Back with input didn't ask \"" + SAVE_FLOAT_PROMPT + "\"");
        assertSoft(soft);
    }

    // ------------------------------------------------------------------ request / reject / approve

    @Test
    @Order(4)
    @DisplayName("APC-03 · user1 requests this run's float (50, Run of Show): \"Float request submitted!\", the row reads \"Awaiting Approval\" · £50.00 \"Requested\"; user2's open Approval Queue lists it (\"Pending\")")
    void requestRunFloat() {
        requireDataChanges("user1 requests this run's 50 float (floats can't be deleted; it is closed by the run's last batch)");
        requireRunStarted();
        Phone a = phone("user2");
        PettyCashPage ap = queue(a, true);
        Map<String, String> r = requestFloat("50", mainPurpose());
        assertEquals("", r.get("error"), "The float form refused: " + r.get("error"));
        String ref = r.get("ref");
        assertFalse(ref.isEmpty(), "No new float on user1's Float Request list for \"" + mainPurpose() + "\"");
        chainPut("float", ref);
        screenshot("petty-cash-float-requested");

        Map<String, String> live = ap.waitQueueRow(ref, Duration.ofSeconds(25));
        Map<String, String> row = live != null ? live : ap.queueRowAfterRefresh(ref);
        System.out.println(">>> user2's queue: " + (live != null ? "live " + live : row != null ? "only after pull-to-refresh " + row : "NOT listed"));
        if (live == null && row != null) {
            System.out.println("!!! FINDING: user2's open Approval Queue didn't show the new float live (no listener for created floats); it came after pull-to-refresh");
        }
        assertEquals("Awaiting Approval", r.get("tvStatus"), "user1's row: " + r);
        assertNotNull(row, "user2's Approval Queue → Float Requests doesn't list #" + ref + " (even after pull-to-refresh). Rows: " + ap.queueRows());
        List<String> soft = new ArrayList<>();
        if (!money(50).equals(r.get("tvAmount")) || !"Requested".equals(r.get("tvAmountLabel"))) soft.add("user1's row amount: " + r);
        if (!crewName().equals(row.get("tvName"))) soft.add("queue row name " + row.get("tvName") + " ≠ " + crewName());
        if (!"Pending".equals(row.get("tvStatus"))) soft.add("queue row status " + row.get("tvStatus"));
        if (!money(50).equals(row.get("tvAmount"))) soft.add("queue row amount " + row.get("tvAmount"));
        if ("false".equals(r.get("yesterdayOff"))) soft.add("yesterday could be picked as the collect date");
        assertSoft(soft);
    }

    @Test
    @Order(5)
    @DisplayName("APC-04 · user2 rejects user1's second float (20): \"Confirm Rejection\" with no reason is refused; with a reason the float reads \"Rejected\" and its detail shows REJECTION REASON")
    void rejectSecondFloat() {
        requireDataChanges("user1 requests a second 20 float and user2 rejects it (it stays Rejected)");
        requireRunStarted();
        String reason = "e2e Android reject " + run();
        Map<String, String> r = requestFloat("20", secondPurpose());
        if (!r.get("error").isEmpty() || r.get("ref").isEmpty()) {
            fail("user1's second float wasn't created (" + (r.get("error").isEmpty() ? "no new row" : r.get("error")) + ")");
        }
        String ref = r.get("ref");
        chainPut("float2", ref);
        String title = "#" + ref + " — Float Request";

        PettyCashPage ap = openInQueue(ref, true);
        assertTrue(ap.isFloatApproval(ref, Duration.ofSeconds(20)), "\"" + title + "\" should open. Screen: " + ap.describeScreen());
        String pending = ap.pendingBadge();
        String amount = ap.textAfter("REQUESTED AMOUNT");
        List<String> actions = ap.actions();
        System.out.println(">>> user2 on " + title + ": " + pending + " · amount " + amount + " · actions " + actions);
        assertTrue(actions.contains("Reject"), "user2 has no Reject (actions " + actions + ") — user2 must be level 1 of user1's department");
        assertTrue(ap.openRejectPanel(), "\"Reject\" should open the reason panel. Screen: " + ap.describeScreen());
        boolean notice = ap.hasText(REJECT_NOTICE, Duration.ofSeconds(2));
        ap.confirmRejection("");
        boolean refused = ap.rejectPanelShown() && ap.toolbarTitle().equalsIgnoreCase(title);
        assertTrue(refused, "An empty reason must not reject (toast \"Please enter a reason\"): the panel should stay. Screen: " + ap.describeScreen());
        ap.confirmRejection(reason);
        assertTrue(ap.waitLeft(title, Duration.ofSeconds(20)), "\"Confirm Rejection\" with a reason should close the page. Screen: " + ap.describeScreen());
        Map<String, String> still = ap.queueRowAfterRefresh(ref);

        PettyCashPage pc = floatList(phone("user1"));
        Map<String, String> row = pc.floatRow(ref);
        assertNotNull(row, "user1's list should still show #" + ref);
        assertEquals("Rejected", row.get("tvStatus"), "user1's row: " + row);
        assertTrue(pc.openFloat(ref), "user1 should open #" + ref + ". Screen: " + pc.describeScreen());
        String badge = pc.floatStatusBadge();
        List<String> detail = pc.floatDetailTexts();
        screenshot("petty-cash-float-rejected");
        System.out.println(">>> user1's rejected float: " + badge + " · " + detail);
        assertTrue(detail.contains("REJECTION REASON") && detail.stream().anyMatch(t -> t.contains(reason)),
                "The detail should show REJECTION REASON \"" + reason + "\": " + detail);
        List<String> soft = new ArrayList<>();
        if (!"Rejected".equals(badge)) soft.add("detail pill \"" + badge + "\"");
        if (!"Pending 0/1".equals(pending)) soft.add("pending badge \"" + pending + "\"");
        if (!money(20).equals(amount)) soft.add("REQUESTED AMOUNT \"" + amount + "\"");
        if (!notice) soft.add("no \"" + REJECT_NOTICE + "\"");
        if (still != null) soft.add("still in user2's queue after rejecting");
        assertSoft(soft);
    }

    @Test
    @Order(6)
    @DisplayName("APC-05 · user2 approves this run's float (\"Approve\", no confirmation): it leaves the queue; user1's row reads \"Approved\"")
    void approveRunFloat() {
        requireDataChanges("user2 approves this run's float");
        String ref = requireFloat();
        String title = "#" + ref + " — Float Request";
        PettyCashPage ap = openInQueue(ref, true);
        assertTrue(ap.isFloatApproval(ref, Duration.ofSeconds(20)), "\"" + title + "\" should open. Screen: " + ap.describeScreen());
        List<String> actions = ap.actions();
        System.out.println(">>> user2 on " + title + ": " + ap.pendingBadge() + " · actions " + actions);
        assertTrue(actions.contains("Approve"), "user2 has no Approve (actions " + actions + ")");
        assertTrue(ap.tapAction("Approve"), "\"Approve\" should be tappable");
        assertTrue(ap.waitLeft(title, Duration.ofSeconds(20)), "Approve should close the page (else it failed: \"Approve failed: …\"). Screen: "
                + ap.describeScreen());
        Map<String, String> still = ap.queueRowAfterRefresh(ref);
        Map<String, String> row = crewFloatRow(ref);
        System.out.println(">>> after approve: user2 queue " + still + " · user1 row " + row);
        assertNotNull(row, "user1's list should show #" + ref);
        assertEquals("Approved", row.get("tvStatus"), "user1's row: " + row);
        assertSoft(still == null ? List.of() : List.of("#" + ref + " is still in user2's queue after Approve: " + still));
    }

    // ------------------------------------------------------------------ web: Ready to Collect, Collected

    @Test
    @Order(7)
    @DisplayName("APC-06 · On the web the accountant makes it Ready to Collect: user1's row reads \"Ready to Collect\"; the claim form says \"You don't have an active float…\" with Submit off; Cash Extension offers no top-up")
    void readyToCollect() {
        requireDataChanges("the web accountant makes this run's float Ready to Collect");
        String ref = requireFloat();
        Object w = webSteps("APC-06 Ready to Collect", step("readyToCollect", ref)).get(0);
        assertTrue(ok(w), "The web didn't make #" + ref + " Ready to Collect: " + said(w));
        Phone p = phone("user1");
        PettyCashPage pc = floatList(p);
        Map<String, String> row = pc.floatRow(ref);
        assertTrue(pc.backToSections(PETTY_CASH) && pc.openSection(SUBMIT_RECEIPTS), "Submit Receipts should open. Screen: " + pc.describeScreen());
        assertTrue(pc.openNewClaim(false), "\"New Expense Claim\" should open the claim form. Screen: " + pc.describeScreen());
        String err = pc.claimError();
        boolean on = pc.claimSubmitEnabled();
        screenshot("petty-cash-submit-before-collect");
        pc.leaveClaimFormDiscarding();
        assertTrue(pc.backToSections(PETTY_CASH) && pc.openSection(CASH_EXTENSION), "Cash Extension should open. Screen: " + pc.describeScreen());
        pc.waitCashExtension();
        boolean fab = pc.topUpFabShown();
        System.out.println(">>> web: " + said(w) + " · user1 row " + row + " · claim form '" + err + "' submit=" + on + " · top-up FAB=" + fab);
        assertNotNull(row, "user1's list should show #" + ref);
        assertEquals("Ready to Collect", row.get("tvStatus"), "user1's row: " + row);
        assertEquals(NO_ACTIVE_FLOAT, err, "The claim form should refuse without a collected float");
        assertFalse(on, "Submit should be off without a collected float");
        assertFalse(fab, "Cash Extension offers \"" + TOP_UP_FAB + "\" only with a collected float");
    }

    @Test
    @Order(8)
    @DisplayName("APC-07 · On the web the accountant marks it Collected: user1's row reads \"Collected\" — BALANCE £50.00, SPENT £0.00, ISSUED £50.00; the claim form opens on \"Reduce My Float\"")
    void collected() {
        requireDataChanges("the web accountant marks this run's float Collected");
        String ref = requireFloat();
        Object w = webSteps("APC-07 Mark Collected", step("markCollected", ref)).get(0);
        assertTrue(ok(w), "The web didn't mark #" + ref + " Collected: " + said(w));
        Phone p = phone("user1");
        PettyCashPage pc = floatList(p);
        Map<String, String> row = pc.floatRow(ref);
        assertNotNull(row, "user1's list should show #" + ref);
        if ("Collected".equals(row.get("tvStatus"))) chainPut("collected", true);
        assertTrue(pc.backToSections(PETTY_CASH) && pc.openSection(SUBMIT_RECEIPTS), "Submit Receipts should open. Screen: " + pc.describeScreen());
        assertTrue(pc.openNewClaim(false), "\"New Expense Claim\" should open the claim form. Screen: " + pc.describeScreen());
        String chooser = pc.chooseFloatIfAsked(ref);
        String err = pc.claimError();
        boolean on = pc.claimSubmitEnabled();
        String settlement = pc.settlement();
        screenshot("petty-cash-submit-ready");
        pc.leaveClaimFormDiscarding();
        System.out.println(">>> web: " + said(w) + " · user1 row " + row + " · claim form chooser '" + chooser + "' error '" + err
                + "' submit=" + on + " settlement '" + settlement + "'");
        assertEquals("Collected", row.get("tvStatus"), "user1's row: " + row);
        assertEquals("", err, "The claim form shouldn't refuse with a collected float");
        assertTrue(on, "Submit should be on with a collected float");
        List<String> soft = new ArrayList<>();
        if (!REDUCE.equals(settlement)) soft.add("settlement \"" + settlement + "\"");
        if (!"BALANCE".equalsIgnoreCase(row.get("tvBalanceLabel")) || !money(50).equals(row.get("tvBalanceValue"))) soft.add("BALANCE: " + row);
        if (!"SPENT".equalsIgnoreCase(row.get("tvSpentLabel")) || !money(0).equals(row.get("tvSpentValue"))) soft.add("SPENT: " + row);
        if (!"ISSUED".equalsIgnoreCase(row.get("tvIssuedLabel")) || !money(50).equals(row.get("tvIssuedValue"))) soft.add("ISSUED: " + row);
        if (!("Spent " + money(0) + " of " + money(50)).equals(row.get("tvProgressLabel"))) soft.add("progress \"" + row.get("tvProgressLabel") + "\"");
        if (!chooser.isEmpty()) soft.add("user1 holds another collected float (the claim form asks \"" + chooser + "\")");
        assertSoft(soft);
    }

    // ------------------------------------------------------------------ the tool's full spec (user, 22 Nov)

    @Test
    @Order(9)
    @DisplayName("APC-08 · A float overridden on the web: user1 requests 10, the web accountant overrides it in the Approval Queue (\"Override\"); user1's row reads \"Approved\"; the web then closes it (Ready to Collect → Collected → full cash return)")
    void floatOverridden() {
        requireDataChanges("user1 requests a 10 float that the web overrides and then closes (closed floats stay)");
        requireRunStarted();
        String purpose = "e2e Android float override " + run();
        Map<String, String> r = requestFloat("10", purpose);
        if (!r.get("error").isEmpty() || r.get("ref").isEmpty()) {
            fail("user1's float to override wasn't created (" + (r.get("error").isEmpty() ? "no new row" : r.get("error")) + ")");
        }
        String ref = r.get("ref");
        chainPut("floatOverride", ref);
        Object w = webSteps("APC-08 override #" + ref, WebSteps.from(MJS, "overrideFloat", ref)).get(0);
        Map<String, String> row = crewFloatRow(ref);
        String after;
        if (ok(w)) {
            // An approved float is open: the web closes it right away, so the run's float stays user1's only open one.
            Object s = webSteps("APC-08 close #" + ref, WebSteps.from(MJS, "settleEarlierFloats", List.of(ref), person("user1"))).get(0);
            after = (ok(s) ? "closed on the web: " : "NOT closed on the web: ") + map(s).get("floats");
        } else {
            after = "cleanup: user2 → " + rejectFloatAs("user2", ref, cleanupReason());
        }
        screenshot("petty-cash-float-overridden");
        System.out.println(">>> web override: " + w + " · user1's row " + row + " · " + after);
        assertTrue(ok(w), "The web accountant couldn't override #" + ref + ": " + said(w) + " (" + after + ")");
        assertNotNull(row, "user1's list should show #" + ref);
        assertEquals("Approved", row.get("tvStatus"), "user1's row after the web override: " + row);
        assertSoft(after.startsWith("closed") ? List.of() : List.of(after));
    }

    @Test
    @Order(10)
    @DisplayName("APC-09 · Float capping on the phone's float form: the web sets a flat cap (£40), then a weekly-salary cap (×1, £30 with no deal), for the run; user1's request over the cap is refused with its message; the cap is put back as recorded")
    void floatCap() {
        requireDataChanges("sets the float request cap on the web for the run (put back as recorded); an over-cap float the phone sends is rejected by user2 as cleanup");
        requireRunStarted();
        Map<String, Object> flatCap = new LinkedHashMap<>();
        flatCap.put("enabled", true);
        flatCap.put("basis", "max_amount");
        flatCap.put("max_amount", 40);
        flatCap.put("salary_multiplier", null);
        Map<String, Object> flatSet = map(webSteps("APC-09 flat cap £40", WebSteps.from(MJS, "setFloatCap", flatCap)).get(0));
        recordPutBack("cap", flatSet.get("before"));
        List<String> problems = new ArrayList<>();
        Map<String, String> flat = Map.of();
        Map<String, String> weekly = Map.of();
        Map<String, Object> back = Map.of();
        try {
            flat = overCapAttempt("45", "e2e Android float cap flat " + run());
            Map<String, Object> weeklyCap = new LinkedHashMap<>();
            weeklyCap.put("enabled", true);
            weeklyCap.put("basis", "weekly_salary");
            weeklyCap.put("max_amount", 30);
            weeklyCap.put("salary_multiplier", 1);
            Map<String, Object> weeklySet = map(webSteps("APC-09 weekly cap ×1 / £30", WebSteps.from(MJS, "setFloatCap", weeklyCap)).get(0));
            System.out.println(">>> caps: flat " + flatSet + " · weekly " + weeklySet);
            // Android quotes no figure for the weekly basis (RequestCap.limitFor → null), so the request is far above any rate.
            weekly = overCapAttempt("9999", "e2e Android float cap weekly " + run());
        } finally {
            back = map(webSteps("APC-09 cap back", WebSteps.from(MJS, "setFloatCap", flatSet.get("before"))).get(0));
            if (String.valueOf(back.get("after")).equals(String.valueOf(flatSet.get("before")))) clearPutBack("cap");
            System.out.println(">>> cap put back: " + back);
        }
        screenshot("petty-cash-float-cap");
        for (Map.Entry<String, Map<String, String>> e : Map.of("flat £40 (45 asked)", flat, "weekly ×1 / £30 (9999 asked)", weekly).entrySet()) {
            Map<String, String> a = e.getValue();
            if ("true".equals(a.get("sent"))) {
                problems.add(e.getKey() + ": the phone SENT an over-cap request with no refusal (only the line \"" + a.get("helperAfter")
                        + "\") → #" + a.get("ref") + ", " + a.get("cleanup"));
            } else if (!a.getOrDefault("error", "").matches("(?is).*(cap|exceed|maximum).*")) {
                problems.add(e.getKey() + ": refused, but not with a cap message: \"" + a.get("error") + "\"");
            }
        }
        if (!String.valueOf(flat.get("helperBefore")).contains("40")) problems.add("flat cap line before typing: \"" + flat.get("helperBefore") + "\"");
        if (!String.valueOf(back.get("after")).equals(String.valueOf(flatSet.get("before")))) {
            problems.add("the cap wasn't put back: " + back.get("after") + " ≠ " + flatSet.get("before") + " (the SWEEP retries)");
        }
        assertSoft(problems);
    }

    /** user1's float form: the cap line, then {@code amount} over the cap, Run of Show, today, purpose → Submit. */
    private Map<String, String> overCapAttempt(String amount, String purpose) {
        Phone p = phone("user1");
        PettyCashPage pc = floatList(p);
        assertTrue(pc.openNewFloat(), "\"New Float\" should open the form. Screen: " + pc.describeScreen());
        Map<String, String> out = new LinkedHashMap<>();
        if (pc.waitFloatCurrency(Duration.ofSeconds(15)).isEmpty()) pc.pickCurrency("tvFloatCurrency", "GBP");
        out.put("helperBefore", pc.floatCapHelper());
        pc.typeFloatAmount(amount);
        out.put("helperAfter", pc.floatCapHelper());
        pc.pickHowLong("Run of Show");
        pc.pickCollectToday();
        pc.typePurpose(purpose);
        pc.tapSubmitFloat();
        String err = pc.waitFloatSent(Duration.ofSeconds(40));
        out.put("error", err);
        out.put("sent", String.valueOf(err.isEmpty()));
        if (!err.isEmpty()) {
            pc.cancelFloatForm();
        } else {
            pc.waitList(Duration.ofSeconds(30));
            pc.search(purpose);
            List<Map<String, String>> rows = pc.floatRows(false);
            String ref = rows.isEmpty() ? "" : rows.get(0).get("ref");
            out.put("ref", ref);
            // The kit's rule for its floats left awaiting approval: the approver rejects them.
            out.put("cleanup", ref.isEmpty() ? "not found on the list to clean up" : "user2 → " + rejectFloatAs("user2", ref, cleanupReason()));
        }
        System.out.println(">>> over-cap " + amount + ": " + out);
        return out;
    }
}
