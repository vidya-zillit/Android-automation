package com.zillit.automation.tests;

import com.zillit.automation.core.DeviceUser;
import com.zillit.automation.core.KitState;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.core.WebSteps;
import com.zillit.automation.pages.DealMemoPage;
import com.zillit.automation.pages.DealMemoPage.Row;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.opentest4j.TestAbortedException;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.zillit.automation.core.WebSteps.from;
import static com.zillit.automation.core.WebSteps.step;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tools → DEAL MEMO — the crew / approver / coordinator side on Android, mirroring the iOS kit
 * (ios-e2e/deal-memo: SEED, IDM-01 … IDM-11) and the web kit's read-only cases where Android has
 * the screen (zillit_web/e2e/deal-memo). Case plan: android-map-deal-memo-talent.md (ADM-nn).
 *
 * <p>Role slots (whoever is logged in on each device is that slot's user, read from Settings):
 * <ul>
 *   <li>user1 — crew: their own deal (My Deal, Complete Your Details, sign, Send for Approval) and My NDA.</li>
 *   <li>user2 — Deal Memo approver: level 1 of user1's deal's department, set on the web by SEED.</li>
 *   <li>user3 — optional coordinator for the read-only All Deals / Notices / Create gate / Edit
 *       checks: SEED gives them Deal Memo Viewing + Posting on the web and the SWEEP puts them
 *       back. Without a user3 device they run on user2 (read-only checks; All Deals / Notices come with Posting or
 *       the Accounts department).</li>
 *   <li>Web (accountant side, run by the suite with the iOS kit's own web steps): user1's Deal
 *       Memo Viewing, a Non-Union deal issued to user1 ({@code issueDealTo}, the web kit's "e2e
 *       Non-Union UK Setup") unless one is Issued / Awaiting Approval, and the department's Deal
 *       Memo level 1 = user2 ({@code setDealLevels}, which REPLACES that department's levels).</li>
 * </ul>
 *
 * <p>Data (user decisions, 20–21 Nov): as on iOS, the issued deal, its signatures and the
 * approval are KEPT — user1 ends with an Approved / Active deal; the department's levels and
 * user1's Viewing stay. Signing happens only where the web / iOS kits sign (crew signs and sends;
 * approver signs and approves), always with a NEW typed signature "e2e Android &lt;signer&gt;" —
 * never a saved one, which may be the user's real signature (user, 22 Nov). Android keeps each new
 * one in the signer's e-Signature library (accepted) and holds at most 3, so a full library stops
 * the signing with that reason. Complete Your Details PATCHes the whole deal 1.5 s after any edit:
 * ADM-03 only looks; ADM-06 fills the empty required fields as the iOS / web kits do, including
 * the UK PAYE declarations (the web kit's first choices) and a required passport / ID scan (the
 * fixture image, pushed to the device's Pictures). user3's rights are recorded in
 * {@code ~/Downloads/zillit-e2e/android-deal-memo/kit-state.json} and put back by the SWEEP.
 * Writes need ZILLIT_ALLOW_DATA_CHANGES=true (and ZILLIT_WEB_PROFILE for the web steps).
 *
 * <p>Left out (Android can't undo them): a real crew Reject (ADM-08 only checks the sheet needs a
 * reason, then Cancel), Chase (ADM-16), the amendment acknowledgement (ADM-12, needs a web amend
 * of the live deal), the builder / setup / Update Nominals / pay-breakdown editors (they autosave
 * real data), NDA signing, notices. Not on Android: tabs, Overview, Export, Global Production
 * Rates, the external portal and page addresses (web DM-01/02/03/05/42/43/47/58/75).
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DealMemoTest extends RoleSuiteTest {

    private static final String KIT = "android-deal-memo";
    private static final String WEB_KIT = "deal-memo";
    private static final List<String> GRID_TOOL = List.of("Deal Memo", "Deal Memos");

    /** user1's deal's department (SEED), its approval level holds user2. */
    private String dept;
    /** ADM-03: starred fields still empty (null = not read this run). */
    private List<String> gaps;
    private boolean sent;
    private boolean approved;

    @Override
    protected List<Slot> slots() {
        return List.of(
                new Slot("user1", "Crew: their own deal (My Deal, Complete Your Details, sign, Send for Approval) and My NDA"),
                new Slot("user2", "Deal Memo approver: level 1 of user1's deal's department (SEED sets it on the web)"),
                new Slot("user3", "Optional coordinator (Deal Memo Posting, given on the web by SEED and put back): All Deals, Notices, Create gate, Edit"));
    }

    // ------------------------------------------------------------ helpers

    private DealMemoPage menu(Phone p) {
        openTool(p, DealMemoPage.TOOL_NAMES);
        DealMemoPage dm = new DealMemoPage(p.driver);
        assertTrue(dm.waitMenu(Duration.ofSeconds(45)), p.slot + ": Deal Memo should open on its menu (\"DEAL MEMO\", \"My Deal\"). Screen: "
                + dm.describeScreen());
        return dm;
    }

    private DealMemoPage myDeal(Phone p) {
        DealMemoPage dm = menu(p);
        assertTrue(dm.openMenuRow("My Deal", "MY DEAL"), p.slot + ": \"My Deal\" should open \"MY DEAL\". Screen: " + dm.describeScreen());
        assertTrue(dm.waitList(Duration.ofSeconds(30)), p.slot + ": My Deal should show the deal or \"" + DealMemoPage.NO_DEAL
                + "\". Screen: " + dm.describeScreen());
        return dm;
    }

    /** user1's My Deal row, polled until its status matches {@code statusRx} (or the timeout). */
    private Row myDealRow(Phone p, String statusRx, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        Row row;
        do {
            DealMemoPage dm = myDeal(p);
            row = dm.firstRow();
            if (row != null && row.status().matches(statusRx)) return row;
            dm.pullToRefresh();
            row = dm.firstRow();
            if (row != null && row.status().matches(statusRx)) return row;
            pause(4000);
        } while (System.currentTimeMillis() < deadline);
        return row;
    }

    /** user1's deal page from My Deal (fails when there is no deal). */
    private DealMemoPage openMyDeal(Phone p, String... wantStatus) {
        DealMemoPage dm = myDeal(p);
        Row row = dm.firstRow();
        assertNotNull(row, p.slot + " (" + p.who().name() + ") has no deal on My Deal (\"" + dm.emptyText()
                + "\") — SEED issues one on the web");
        if (wantStatus.length > 0) {
            assertTrue(List.of(wantStatus).contains(row.status()), p.slot + "'s deal is " + row.status() + ", this case needs "
                    + String.join(" or ", wantStatus) + " (SEED issues a deal when user1 has none Issued or Awaiting Approval)");
        }
        assertTrue(dm.openRow(null, null), "The My Deal row should open the deal page. Screen: " + dm.describeScreen());
        assertTrue(dm.dealError().isEmpty(), "The deal page failed to load: " + dm.dealError());
        return dm;
    }

    private DealMemoPage queue(Phone p) {
        DealMemoPage dm = menu(p);
        requireRole(dm.menuRows().contains("Approval Queue"), p.slot + " (" + p.who().name()
                + ") has no \"Approval Queue\" row (a Deal Memo approver of user1's department)");
        assertTrue(dm.openMenuRow("Approval Queue", "APPROVAL QUEUE"), "\"Approval Queue\" should open. Screen: " + dm.describeScreen());
        dm.waitList(Duration.ofSeconds(30));
        return dm;
    }

    /**
     * The coordinator for the read-only All Deals / Notices / Create gate / Edit checks: user3 when a third device is set,
     * else user2. These checks only look. All Deals and Notices come with Deal Memo Posting or the Accounts department,
     * and user2, the approver, is usually an accountant. A case that finds user2 without them fails, saying so. 24 Nov:
     * with two phones they failed "No user3 device", and no case may be skipped or blocked.
     */
    private Phone coordinator() {
        if (slotConfigured("user3")) return phone("user3");
        Phone p = phone("user2");
        System.out.println(">>> coordinator checks on user2 (" + p.who().name() + "): no user3 device");
        return p;
    }

    private DealMemoPage allDeals(Phone p) {
        DealMemoPage dm = menu(p);
        requireRole(dm.menuRows().contains("All Deals"), p.slot + " (" + p.who().name()
                + ") has no \"All Deals\" (Deal Memo Posting or the Accounts department) — SEED gives Posting on the web");
        assertTrue(dm.openMenuRow("All Deals", "ALL DEALS"), "\"All Deals\" should open. Screen: " + dm.describeScreen());
        dm.waitList(Duration.ofSeconds(30));
        return dm;
    }

    /** Polls the Tools tab until the Deal Memo row is listed (rights reach the app over the socket). */
    private boolean waitToolRow(Phone p, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        boolean relaunched = false;
        while (System.currentTimeMillis() < deadline) {
            p.goHome(project());
            if (DealMemoPage.toolRowListed(p.driver, DealMemoPage.TOOL_NAMES)) return true;
            if (!relaunched && System.currentTimeMillis() > deadline - timeout.toMillis() / 2) {
                p.relaunch();
                p.enterProject(project(), Duration.ofSeconds(90));
                relaunched = true;
            }
            pause(5000);
        }
        return false;
    }

    private static Map<String, Object> plan(Map<String, Object> who, Map<String, Object> set) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("who", who);
        m.put("tools", GRID_TOOL);
        m.put("set", set);
        return m;
    }

    /** Adds rights records for people not recorded yet (an earlier, unfinished run keeps the true "before"). */
    @SuppressWarnings("unchecked")
    private static List<Object> mergeRecords(Object existing, Object fresh) {
        List<Object> out = existing instanceof List<?> l ? new ArrayList<>((List<Object>) l) : new ArrayList<>();
        if (fresh instanceof List<?> f) {
            for (Object r : f) {
                if (!(r instanceof Map<?, ?> rm)) continue;
                boolean known = out.stream().anyMatch(o -> o instanceof Map<?, ?> om && sameWho(om.get("who"), rm.get("who")));
                if (!known) out.add(r);
            }
        }
        return out;
    }

    private static boolean sameWho(Object a, Object b) {
        if (!(a instanceof Map<?, ?> x) || !(b instanceof Map<?, ?> y)) return false;
        return String.valueOf(x.get("name")).equalsIgnoreCase(String.valueOf(y.get("name")))
                && String.valueOf(x.get("designation")).equalsIgnoreCase(String.valueOf(y.get("designation")));
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------ SEED (web)

    @Test
    @Order(0)
    @DisplayName("SEED · On the web: user1 gets Deal Memo Viewing and an Issued deal (a new Non-Union deal unless one is Issued or Awaiting Approval); the deal's department's Deal Memo level 1 = user2 (kept); user3, when set, gets Deal Memo Viewing + Posting (put back by the SWEEP)")
    void seed() {
        requireDataChanges("user1's Deal Memo Viewing, a deal issued to user1 and its department's approval level, on the web");
        Phone crew = phone("user1");
        phone("user2");
        Map<String, Object> c = person("user1");
        Map<String, Object> a = person("user2");

        // user1's Viewing (kept, as on iOS); rights.mjs tolerates a project admin (no grid row).
        List<Object> viewing = web(WEB_KIT, "SEED · user1 Viewing",
                from("./rights.mjs", "seed", List.of(plan(c, Map.of("Viewing", true)))));
        System.out.println(">>> user1 Deal Memo rights: " + viewing);

        // Optional coordinator: Viewing + Posting, recorded and put back by the SWEEP.
        if (slotConfigured("user3")) {
            try {
                Map<String, Object> u3 = person("user3");
                List<Object> rec = web(WEB_KIT, "SEED · user3 Posting",
                        from("./rights.mjs", "seed", List.of(plan(u3, Map.of("Viewing", true, "Posting", true)))));
                KitState.patch(KIT, Map.of("rightsBefore", mergeRecords(KitState.read(KIT).get("rightsBefore"), rec.isEmpty() ? null : rec.get(0))));
                System.out.println(">>> user3 Deal Memo rights: " + rec);
            } catch (AssertionError e) {
                System.out.println(">>> user3 not usable, coordinator cases will skip: " + e.getMessage());
            }
        }

        assertTrue(waitToolRow(crew, Duration.ofSeconds(120)), crew.who().name()
                + " has no Deal Memo row in Tools after the web gave Viewing");
        Row row = myDealRow(crew, ".*", Duration.ZERO);
        String said = row == null ? "no deal" : "kept user1's " + row.status() + " deal " + row.number();
        if (row == null || !row.status().matches("Issued|Awaiting Approval")) {
            // A Draft left on the web (My Deal doesn't list drafts) holds user1 out of the crew picker (24 Nov: DRFT-602696
            // from a failed Time Card issue): deleted first.
            Object found = web(WEB_KIT, "SEED · user1's deal on the web", from("./crew-deal.mjs", "dealOf", c)).stream().findFirst().orElse(null);
            if (found instanceof Map<?, ?> fm && "Draft".equals(String.valueOf(fm.get("status")))) {
                List<Object> del = web(WEB_KIT, "SEED · delete user1's draft " + fm.get("ref"), from("./crew-deal.mjs", "deleteDeal", fm.get("ref")));
                System.out.println(">>> deleted user1's leftover draft " + fm.get("ref") + ": " + del);
            }
            List<Object> r = web(WEB_KIT, "SEED · issue user1's deal", step("issueDealTo", c.get("name")));
            Map<?, ?> res = r.isEmpty() || !(r.get(0) instanceof Map<?, ?> m) ? Map.of() : m;
            if (res.get("refused") != null) {
                fail("The web couldn't issue a deal to " + c.get("name") + ": " + res.get("refused")
                        + (row == null ? "" : " (user1's deal now: " + row.status() + ")"));
            }
            said = "issued " + str(res.get("ref")) + " (filled: " + str(res.get("filled")) + ")";
            row = myDealRow(crew, "Issued|Awaiting Approval", Duration.ofSeconds(90));
        }
        assertNotNull(row, "user1's My Deal shows no deal after SEED (" + said + ")");
        assertTrue(row.status().matches("Issued|Awaiting Approval"), "user1's deal should be Issued or Awaiting Approval, is "
                + row.status() + " (" + said + ")");
        dept = row.department();
        assertFalse(dept.isBlank() || dept.equals("—"), "user1's deal row shows no department (needed for its approval level)");

        List<Object> lv = web(WEB_KIT, "SEED · " + dept + " level 1 = user2", WebSteps.from("./dept-levels.mjs", "setLevelsAs", "deal_memo", dept, List.of(a)));
        Map<?, ?> levels = lv.isEmpty() || !(lv.get(0) instanceof Map<?, ?> m) ? Map.of() : m;
        String saved = str(levels.get("saved"));
        System.out.println(">>> SEED: user1 = " + crew.who() + " · user2 = " + phone("user2").who() + " · deal: " + said
                + " · " + row.status() + " " + row.number() + " · department \"" + dept + "\" levels → " + saved);
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("at", Instant.now().toString());
        rec.put("crew", c);
        rec.put("approver", a);
        rec.put("deal", row.number());
        rec.put("department", dept);
        rec.put("levels", saved);
        KitState.patch(KIT, Map.of("seed", rec));
        assertTrue(saved.matches("(?is).*(saved successfully|builder closed).*"), "The department's Deal Memo levels were not saved: " + saved);
        seeded = true;
    }

    // ------------------------------------------------------------ read-only

    @Test
    @Order(1)
    @DisplayName("ADM-01 · The Deal Memo menu: user1 has \"My Deal\" (\"Your own deal memo\") and \"NDA\"; user2 also has \"Approval Queue\" (\"Deals awaiting your approval\"); user3 has \"All Deals\", \"Notices\", \"Deal Memo Setup\" and \"Create Deal Memo\" in All Deals")
    void menus() {
        Phone c = phone("user1");
        DealMemoPage dm = menu(c);
        List<String> rows = dm.menuRows();
        System.out.println(">>> user1 (" + c.who().name() + ") menu: " + rows);
        assertTrue(rows.contains("My Deal") && dm.menuSubtitleShown("My Deal"), "user1: \"My Deal\" / \"Your own deal memo\". Menu: " + rows);
        assertTrue(rows.contains("NDA"), "user1: \"NDA\". Menu: " + rows);
        if (rows.contains("All Deals")) {
            System.out.println(">>> user1 may post (Deal Memo Posting or the Accounts department): All Deals / Notices / Setup shown");
        }

        Phone a = phone("user2");
        DealMemoPage am = menu(a);
        List<String> arows = am.menuRows();
        System.out.println(">>> user2 (" + a.who().name() + ") menu: " + arows);
        assertTrue(arows.contains("My Deal"), "user2: \"My Deal\". Menu: " + arows);
        requireRole(arows.contains("Approval Queue"), "user2 has no \"Approval Queue\" (a Deal Memo approver)");
        assertTrue(am.menuSubtitleShown("Approval Queue"), "\"Approval Queue\" / \"Deals awaiting your approval\"");

        if (!slotConfigured("user3")) {
            System.out.println(">>> no user3 device: coordinator rows not checked");
            return;
        }
        Phone u3;
        try {
            u3 = phone("user3");
        } catch (AssertionError e) {
            System.out.println(">>> user3 not usable: " + e.getMessage());
            return;
        }
        DealMemoPage cm = menu(u3);
        List<String> crows = cm.menuRows();
        System.out.println(">>> user3 (" + u3.who() + ") menu: " + crows);
        if (u3.who().admin() && !crows.contains("All Deals")) {
            System.out.println("!!! FINDING: user3 is a project admin but has no coordinator rows — Android checks only Deal Memo Posting / Accounts");
        }
        requireRole(crows.containsAll(List.of("All Deals", "Notices", "Deal Memo Setup")),
                "user3 has no All Deals / Notices / Deal Memo Setup (Deal Memo Posting). Menu: " + crows);
        assertTrue(cm.openMenuRow("All Deals", "ALL DEALS"), "\"All Deals\" should open");
        cm.waitList(Duration.ofSeconds(30));
        assertTrue(cm.fabShown(), "All Deals offers \"Create Deal Memo\" to a posting user");
        screenshot("deal-memo-menus");
    }

    @Test
    @Order(2)
    @DisplayName("ADM-02 · user1's My Deal: the row (status pill, \"#DRFT-…\" / \"#DM-…\") or \"You don't have a deal memo yet\"; the deal page has no History icon; Issued → \"Complete Your Details\", \"Reject\" and \"Send for Approval\"; Awaiting Approval → no \"Send for Approval\"; \"DOCUMENTS & SIGNING\" in the body")
    void myDealPage() {
        Phone c = phone("user1");
        DealMemoPage dm = myDeal(c);
        Row row = dm.firstRow();
        if (row == null) {
            assertEquals(DealMemoPage.NO_DEAL, dm.emptyText(), "My Deal shows neither a deal nor the empty text. Screen: " + dm.describeScreen());
            assertFalse(seeded, "SEED issued a deal, but user1's My Deal reads \"" + DealMemoPage.NO_DEAL + "\"");
            return;
        }
        System.out.println(">>> user1's deal: " + row);
        assertTrue(row.status().matches(DealMemoPage.STATUS_RX), "Status pill expected, got '" + row.status() + "'");
        assertTrue(row.number().matches("#(DRFT|DM)-.+|—"), "Deal number \"#DRFT-…\" / \"#DM-…\" expected, got '" + row.number() + "'");
        assertTrue(dm.openRow(null, null), "The row should open the deal page. Screen: " + dm.describeScreen());
        assertFalse(dm.historyIconShown(), "The deal page opened from My Deal has no History icon");
        List<String> soft = new ArrayList<>();
        switch (row.status()) {
            case "Issued" -> {
                assertTrue(dm.waitFooter(DealMemoPage.SEND, Duration.ofSeconds(30)), "Issued: footer \"Send for Approval\". Footer: " + dm.footer());
                assertTrue(dm.footer().contains("Reject"), "Issued: footer \"Reject\". Footer: " + dm.footer());
                assertTrue(dm.completeYourDetailsShown(), "Issued: \"Complete Your Details\" expected");
                // An Issued deal carries its DM- number (the web's All Deals lists the same "DM-…"; 24 Nov) or, on older
                // builds, a DRFT- one.
                if (!row.number().matches("#(DM|DRFT)-.+")) soft.add("an Issued deal reads " + row.number() + " (\"#DM-…\" / \"#DRFT-…\" expected)");
            }
            case "Awaiting Approval" -> {
                dm.waitFooter("Reject", Duration.ofSeconds(15));
                assertFalse(dm.footer().contains(DealMemoPage.SEND), "Awaiting Approval: no \"Send for Approval\". Footer: " + dm.footer());
                assertTrue(dm.completeYourDetailsShown(), "Awaiting Approval: \"Complete Your Details\" still offered");
            }
            case "Active", "Deactivated", "Completed", "Cancelled" ->
                    assertFalse(dm.completeYourDetailsShown(), row.status() + ": no \"Complete Your Details\"");
            default -> System.out.println(">>> footer on " + row.status() + ": " + dm.footer());
        }
        boolean docs = dm.webTextShown("DOCUMENTS\\s*&(amp;)?\\s*SIGNING", 10);
        System.out.println(">>> footer " + dm.footer() + " · \"DOCUMENTS & SIGNING\" in the WebView: " + docs);
        if (!docs) System.out.println("!!! the WebView body's \"DOCUMENTS & SIGNING\" wasn't readable (WebView accessibility nodes)");
        screenshot("deal-memo-my-deal");
        assertTrue(soft.isEmpty(), String.join("; ", soft));
    }

    @Test
    @Order(3)
    @DisplayName("ADM-03 · Complete Your Details, looked at without typing: \"STEP 1 OF 4\" Crew Details → Emergency Details → Representative Details → Bank Details (\"Save Details\"); \"Full Legal Name *\", \"Emergency Contact Name *\", \"Bank Name *\", \"Account Holder Name *\"; Back closes it, step by step")
    void completeDetailsLooked() {
        Phone c = phone("user1");
        DealMemoPage dm = openMyDeal(c, "Issued", "Awaiting Approval");
        List<String> footerBefore = dm.footer();
        assertTrue(dm.openCompleteYourDetails(), "\"Complete Your Details\" should open \"COMPLETE YOUR DETAILS\". Screen: " + dm.describeScreen());
        List<String> stars = new ArrayList<>();
        List<String> empty = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            assertTrue(dm.stepCount().equalsIgnoreCase("Step " + (i + 1) + " of 4"), "Step counter \"STEP " + (i + 1) + " OF 4\", got '" + dm.stepCount() + "'");
            assertEquals(DealMemoPage.CYD_STEPS.get(i), dm.stepTitle(), "Step " + (i + 1) + " title");
            stars.addAll(dm.starredLabels());
            empty.addAll(dm.emptyStarred(i));
            if (i == 0) {
                empty.addAll(dm.ukPayeMissing());
                if (dm.passportMissing()) empty.add("Passport / ID");
            }
            if (i < 3) {
                assertEquals("Next", dm.nextLabel(), "Step " + (i + 1) + " button");
                assertTrue(dm.cydNext(), "\"Next\" should move on");
            } else {
                assertEquals("Save Details", dm.nextLabel(), "The last step's button");
            }
        }
        gaps = empty;
        System.out.println(">>> starred labels: " + stars + " · starred and empty: " + empty);
        List<String> missing = new ArrayList<>();
        for (String want : new String[]{"Full Legal Name", "Emergency Contact Name", "Bank Name", "Account Holder Name"}) {
            if (stars.stream().noneMatch(s -> s.matches("(?i)" + java.util.regex.Pattern.quote(want) + "\\s*\\*"))) missing.add(want + " *");
        }
        assertTrue(dm.leaveCompleteYourDetails(), "Back should step back and close Complete Your Details. Screen: " + dm.describeScreen());
        assertTrue(dm.waitDealPage(Duration.ofSeconds(30)), "Back on the deal page");
        assertTrue(missing.isEmpty(), "Always-required labels missing their red \" *\": " + missing);
        assertEquals(footerBefore, dm.footer(), "The deal page's footer is unchanged after looking at the details");
    }

    @Test
    @Order(4)
    @DisplayName("ADM-04 · user1's NDA: \"MY NDA\" — \"No NDA yet\" / \"Nothing has been sent to you. If production sends one it will appear here.\", or the NDA's status (\"Not Signed\" / \"Awaiting Countersign\" / \"Signed\" / \"Declined\") with \"View PDF\" / \"Sign NDA\"; nothing signed")
    void myNda() {
        Phone c = phone("user1");
        DealMemoPage dm = menu(c);
        assertTrue(dm.tapText("NDA"), "The \"NDA\" row should open");
        boolean mine = dm.waitToolbarTitle("MY NDA", Duration.ofSeconds(20));
        if (!mine && dm.waitToolbarTitle("NDA", Duration.ofSeconds(3))) {
            System.out.println(">>> user1 may post: \"NDA\" opens the register, not My NDA");
            assertTrue(dm.hasText("All", Duration.ofSeconds(10)), "The NDA register shows its chips. Screen: " + dm.describeScreen());
            return;
        }
        assertTrue(mine, "\"NDA\" should open \"MY NDA\". Screen: " + dm.describeScreen());
        List<String> nda = dm.myNda();
        System.out.println(">>> My NDA: " + nda);
        assertTrue(nda.contains("No NDA yet") || nda.stream().anyMatch(s -> s.matches("status=(Not Signed|Awaiting Countersign|Signed|Declined)")),
                "My NDA shows neither \"No NDA yet\" nor an NDA status: " + nda + " · " + dm.describeScreen());
        screenshot("deal-memo-my-nda");
    }

    @Test
    @Order(5)
    @DisplayName("ADM-05 · user2's Approval Queue: \"Pending (n)\" / \"Approved (n)\" / \"Rejected (n)\", each with rows or its empty text; search ignores spaces and case, nonsense → \"No results for …\"; \"Filter & Sort\" with its 7 status chips and 4 sorts; nothing approved or deleted")
    void approvalQueue() {
        Phone a = phone("user2");
        DealMemoPage dm = queue(a);
        List<String> chips = dm.bucketChips();
        System.out.println(">>> buckets: " + chips);
        for (String b : new String[]{"Pending", "Approved", "Rejected"}) {
            assertTrue(chips.stream().anyMatch(x -> x.startsWith(b + " (")), "Bucket chip \"" + b + " (n)\" expected, got " + chips);
        }
        Map<String, String> empties = Map.of("Pending", "Nothing to approve right now", "Approved", "No approved deals yet",
                "Rejected", "No rejected deals");
        String someone = null;
        String bucketWithRows = null;
        for (String b : new String[]{"Pending", "Approved", "Rejected"}) {
            assertTrue(dm.tapBucket(b), "Bucket " + b + " should be selectable");
            dm.waitList(Duration.ofSeconds(15));
            List<String> names = dm.crewNames();
            System.out.println(">>> " + b + ": " + (names.isEmpty() ? dm.emptyText() : names));
            if (names.isEmpty()) {
                assertEquals(empties.get(b), dm.emptyText(), b + " empty text");
            } else if (someone == null) {
                someone = names.get(0);
                bucketWithRows = b;
            }
        }
        if (someone != null) {
            dm.tapBucket(bucketWithRows);
            dm.waitList(Duration.ofSeconds(10));
            dm.search("  " + someone.toUpperCase() + "  ");
            final String who = someone;
            assertTrue(dm.crewNames().stream().anyMatch(n -> n.equalsIgnoreCase(who)), "Search \"  " + someone.toUpperCase()
                    + "  \" should still find " + someone + " (trimmed, any case). Screen: " + dm.describeScreen());
        }
        String q = "zz-nobody-" + (System.currentTimeMillis() % 100000);
        dm.search(q);
        String empty = dm.emptyText();
        System.out.println(">>> search '" + q + "' → " + empty);
        assertTrue(dm.crewNames().isEmpty(), "A nonsense search lists nobody");
        assertTrue(empty.startsWith("No results for") || empties.containsValue(empty), "A nonsense search says \"No results for \\\"" + q
                + "\\\"\", got '" + empty + "'");
        dm.search("");
        assertTrue(dm.openFilter(), "\"Filter\" should open \"Filter & Sort\"");
        List<String> opts = dm.filterOptions();
        System.out.println(">>> Filter & Sort: " + opts);
        dm.back();
        for (String o : new String[]{"All", "Drafts", "Issued to Crew", "Awaiting Approval", "Approved", "Rejected", "Deactivated",
                "Date (newest first)", "Date (oldest first)", "Crew name (A–Z)", "Day rate (high → low)", "Apply"}) {
            assertTrue(opts.contains(o), "Filter & Sort option \"" + o + "\" expected, got " + opts);
        }
        // "Reset" shows only once a filter is changed on this build (24 Nov: the fresh sheet ends with "Apply").
        System.out.println(">>> Filter & Sort " + (opts.contains("Reset") ? "offers" : "doesn't offer") + " \"Reset\" on a fresh sheet");
        screenshot("deal-memo-queue");
    }

    @Test
    @Order(6)
    @DisplayName("ADM-07 · While details are missing, \"Send for Approval\" names them: \"Before you can send for approval\" / \"Details still to complete:\" (+ \"Documents still to sign:\") / \"Ok\"; a body \"Sign\" row asks \"Complete your details before signing\" → \"Cancel\"; nothing is signed or sent")
    void sendGate() {
        Phone c = phone("user1");
        DealMemoPage dm = openMyDeal(c, "Issued");
        assertTrue(gaps == null || !gaps.isEmpty(), "ADM-03 found no empty required field: \"Send for Approval\" would open the signer instead of the gate");
        assertTrue(dm.waitFooter(DealMemoPage.SEND, Duration.ofSeconds(30)), "Footer \"Send for Approval\". Footer: " + dm.footer());
        assertTrue(dm.tapFooter(DealMemoPage.SEND), "\"Send for Approval\" should be tappable");
        String d = dm.dialogText(Duration.ofSeconds(10));
        if (d.isEmpty() && dm.viewerOpen(Duration.ofSeconds(8))) {
            dm.leaveViewerUnsigned();
            assertTrue(false, "No detail gaps: \"Send for Approval\" opened the signer (left unsigned)");
        }
        System.out.println(">>> Send for Approval gate: " + d.replace('\n', ' '));
        dm.tapDialogButton("Ok");
        assertTrue(d.contains(DealMemoPage.SEND_BLOCKER), "\"" + DealMemoPage.SEND_BLOCKER + "\" expected, got '" + d + "'");
        assertTrue(d.contains("Details still to complete:"), "The gate lists \"Details still to complete:\": '" + d + "'");
        assertTrue(dm.footer().contains(DealMemoPage.SEND), "Still Issued (\"Send for Approval\" offered)");

        if (dm.tapWebText("Sign", 8)) {
            String s = dm.dialogText(Duration.ofSeconds(8));
            System.out.println(">>> body \"Sign\" row: " + s.replace('\n', ' '));
            if (s.contains(DealMemoPage.SIGN_BLOCKER)) {
                dm.tapDialogButton("Cancel");
            } else if (dm.viewerOpen(Duration.ofSeconds(3))) {
                dm.leaveViewerUnsigned();
                fail("A body \"Sign\" row opened the signer although details are missing (\"" + DealMemoPage.SIGN_BLOCKER + "\" expected)");
            }
            assertTrue(s.contains(DealMemoPage.SIGN_BLOCKER), "\"" + DealMemoPage.SIGN_BLOCKER + "\" expected from a \"Sign\" row, got '" + s + "'");
        } else {
            System.out.println(">>> no \"Sign\" row in the body (no attached document to sign, or the WebView node isn't readable)");
        }
    }

    @Test
    @Order(7)
    @DisplayName("ADM-08 · \"Reject\" opens \"Reject Deal Memo\"; \"Reject Deal\" with no reason stays, showing \"Reason for rejection (required)\"; \"Cancel\" closes it and the deal is unchanged (a real reject is left out: Android can't undo it)")
    void rejectSheet() {
        Phone c = phone("user1");
        Row before = myDealRow(c, ".*", Duration.ZERO);
        DealMemoPage dm = openMyDeal(c, "Issued", "Awaiting Approval");
        assertTrue(dm.waitFooter("Reject", Duration.ofSeconds(30)), "Footer \"Reject\" expected. Footer: " + dm.footer());
        assertTrue(dm.openRejectSheet(), "\"Reject\" should open \"Reject Deal Memo\". Screen: " + dm.describeScreen());
        assertTrue(dm.blankRejectRefused(), "\"Reject Deal\" with no reason must stay open with \"Reason for rejection (required)\". Screen: "
                + dm.describeScreen());
        assertTrue(dm.cancelRejectSheet(), "\"Cancel\" should close the sheet");
        assertTrue(dm.footer().contains("Reject"), "Back on the deal page with \"Reject\"");
        Row after = myDealRow(c, ".*", Duration.ZERO);
        assertNotNull(after, "user1's deal is still on My Deal");
        assertEquals(before == null ? null : before.status(), after.status(), "The deal's status is unchanged");
    }

    // ------------------------------------------------------------ writes (kept, as on iOS)

    @Test
    @Order(8)
    @DisplayName("ADM-06 · user1 completes their details: every empty starred field on the four steps gets a test value (the iOS / web kits' values), the UK PAYE questions their first choice (\"No — use the starter checklist\", Statement A, Student Loan \"No\" (Yes / Yes doesn't stick on Android), Postgraduate statement 1) and a required \"Passport / ID\" the fixture image → \"Save Details\"; reopened, nothing starred is empty (kept)")
    void fillDetails() {
        requireDataChanges("fills user1's empty required details (each edit autosaves the deal) and saves them — kept");
        Phone c = phone("user1");
        DealMemoPage dm = openMyDeal(c, "Issued");
        assertTrue(dm.openCompleteYourDetails(), "\"Complete Your Details\" should open. Screen: " + dm.describeScreen());
        List<String> filled = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            List<String> f = new ArrayList<>(dm.fillEmptyStarred(i));
            // The starter checklist and the Postgraduate Loan on whichever step shows them (Save Details needs both).
            f.addAll(dm.answerStarterChecklist());
            if (i == 0) {
                f.addAll(dm.answerUkPaye());
                f.addAll(dm.answerStarterChecklist());
                String passport = dm.uploadPassportIfRequired(c.udid);
                if (passport != null) {
                    assertEquals("", passport, "The required \"Passport / ID\" scan should upload (fixture image)");
                    f.add("Passport / ID (fixture image)");
                }
            }
            System.out.println(">>> " + DealMemoPage.CYD_STEPS.get(i) + ": filled " + f);
            filled.addAll(f);
            if (i < 3) assertTrue(dm.cydNext(), "\"Next\" should move on from " + DealMemoPage.CYD_STEPS.get(i));
        }
        if (filled.isEmpty()) {
            System.out.println(">>> no starred field was empty: nothing to save");
            assertTrue(dm.leaveCompleteYourDetails(), "Back should close Complete Your Details");
        } else {
            String saved = dm.saveDetails();
            System.out.println(">>> Save Details → " + (saved.isEmpty() ? "saved, closed" : saved.replace('\n', ' ')));
            assertEquals("", saved, "\"Save Details\" should save and close (filled " + filled + ")");
        }
        assertTrue(dm.waitDealPage(Duration.ofSeconds(40)), "Back on the deal page");

        assertTrue(dm.openCompleteYourDetails(), "Complete Your Details should reopen");
        List<String> left = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            left.addAll(dm.emptyStarred(i));
            if (i == 0) {
                left.addAll(dm.ukPayeMissing());
                if (dm.passportMissing()) left.add("Passport / ID");
            }
            if (i < 3) dm.cydNext();
        }
        dm.leaveCompleteYourDetails();
        gaps = left;
        System.out.println(">>> filled " + filled + " · still empty " + left);
        assertTrue(left.isEmpty(), "Starred fields still empty after Save Details: " + left);
    }

    @Test
    @Order(9)
    @DisplayName("ADM-10 · user1 signs their Issued deal and sends it: \"Send for Approval\" opens the signer (\"DEAL PREVIEW\", then each document to sign) → \"Sign Document\" → \"Choose signature\" → \"Draw New\" → \"Type your signature\" \"e2e Android <name>\" (always new) → \"Ok\" → \"Sign\" → \"Submit\" → \"Yes\"; then \"Send for Approval\" → \"Sent for approval\": the row reads \"Awaiting Approval\" and \"#DM-…\" (kept)")
    void signAndSend() {
        requireDataChanges("signs user1's deal and sends it for approval — kept, as on iOS");
        Phone c = phone("user1");
        String name = c.who().name();
        DealMemoPage dm = openMyDeal(c, "Issued");
        List<String> log = new ArrayList<>();
        boolean done = false;
        for (int round = 0; round < 6 && !done; round++) {
            assertTrue(dm.waitFooter(DealMemoPage.SEND, Duration.ofSeconds(40)), "Footer \"Send for Approval\" expected. Footer: "
                    + dm.footer() + " · log " + log);
            assertTrue(dm.tapFooter(DealMemoPage.SEND), "\"Send for Approval\" should be tappable");
            long deadline = System.currentTimeMillis() + 60_000;
            boolean acted = false;
            while (!acted && System.currentTimeMillis() < deadline) {
                String d = dm.dialogText(Duration.ZERO);
                if (d.contains(DealMemoPage.SEND_CONFIRM)) {
                    dm.tapDialogButton(DealMemoPage.SEND);
                    boolean snack = dm.waitSnackbar("Sent for approval", Duration.ofSeconds(30));
                    log.add("Send for Approval → " + (snack ? "\"Sent for approval\"" : "no snackbar (" + dm.snackbar(Duration.ofSeconds(1)) + ")"));
                    done = true;
                    acted = true;
                } else if (d.contains(DealMemoPage.SEND_BLOCKER) || d.contains(DealMemoPage.SIGN_BLOCKER)) {
                    dm.tapDialogButton(d.contains(DealMemoPage.SIGN_BLOCKER) ? "Cancel" : "Ok");
                    fail("Send for Approval was refused: \"" + d.replace('\n', ' ') + "\" (ADM-06 completes the details) · log " + log);
                } else if (dm.viewerOpen(Duration.ZERO)) {
                    String title = dm.toolbarTitle();
                    String s = dm.signInViewer(name);
                    log.add(title + ": " + s);
                    assertTrue(s.startsWith("signed"), "Signing \"" + title + "\" failed: " + s);
                    assertTrue(dm.waitDealPage(Duration.ofSeconds(60)), "Back on the deal page after signing");
                    String snack = dm.snackbar(Duration.ofSeconds(10));
                    if (!snack.isEmpty()) log.add("snackbar \"" + snack + "\"");
                    acted = true;
                } else {
                    String snack = dm.snackbar(Duration.ZERO);
                    if (snack.startsWith("Couldn't") || snack.contains("failed")) fail("Send for Approval: \"" + snack + "\" · log " + log);
                    pause(700);
                }
            }
            assertTrue(acted, "\"Send for Approval\" opened neither the signer nor a dialog within 60 s. Screen: " + dm.describeScreen());
        }
        System.out.println(">>> ADM-10: " + log);
        assertTrue(done, "The deal wasn't sent for approval after 6 rounds: " + log);
        Row after = myDealRow(c, "Awaiting Approval", Duration.ofSeconds(45));
        System.out.println(">>> user1's deal now: " + after);
        assertNotNull(after, "user1's deal should still be on My Deal");
        assertEquals("Awaiting Approval", after.status(), "user1's deal after Send for Approval");
        sent = true;
        assertTrue(after.number().startsWith("#DM-"), "The reference turns \"#DM-…\" once sent, got " + after.number());
        screenshot("deal-memo-sent");
    }

    @Test
    @Order(10)
    @DisplayName("ADM-11 · user2 approves user1's deal from the Approval Queue: \"Pending (n)\" lists it; the page offers \"Approve & Sign\" and no \"Reject\"; \"Approve & Sign\" → the signer (a new typed \"e2e Android <name>\") → \"Document signed\" → \"Deal approved\"; it leaves Pending; user1's row reads \"Approved\" or \"Active\", with no \"Complete Your Details\" once Active (kept)")
    void approve() {
        requireDataChanges("user2 signs and approves user1's deal — kept, as on iOS");
        assertTrue(sent, "user1's deal wasn't sent for approval in this run (ADM-10)");
        DeviceUser crew = phone("user1").who();
        Phone a = phone("user2");
        DealMemoPage dm = queue(a);
        dm.tapBucket("Pending");
        dm.waitList(Duration.ofSeconds(15));
        Row r = null;
        boolean pulled = false;
        for (int i = 0; i < 6 && r == null; i++) {
            r = dm.rowOf(crew.name(), crew.designation());
            if (r == null) {
                if (i >= 3) {
                    dm.pullToRefresh();
                    pulled = true;
                }
                pause(3000);
            }
        }
        assertNotNull(r, crew.name() + "'s deal isn't in user2's Approval Queue (Pending). Screen: " + dm.describeScreen());
        System.out.println(">>> queue row: " + r + (pulled ? " (needed a pull to refresh)" : ""));
        assertTrue(dm.openRow(crew.name(), crew.designation()), "The queue row should open the deal page");
        assertTrue(dm.waitFooter(DealMemoPage.APPROVE, Duration.ofSeconds(40)), "Footer \"Approve & Sign\" expected (user2 up next). Footer: "
                + dm.footer() + " · " + dm.describeScreen());
        assertFalse(dm.footer().contains("Reject"), "Approvers have no \"Reject\"");
        assertTrue(dm.tapFooter(DealMemoPage.APPROVE), "\"Approve & Sign\" should be tappable");
        String how;
        String d = dm.dialogText(Duration.ofSeconds(4));
        if (d.contains("Approve this deal?")) {
            dm.tapDialogButton(DealMemoPage.APPROVE);
            how = "already signed → confirm";
        } else {
            how = dm.signInViewer(a.who().name());
            assertTrue(how.startsWith("signed"), "Signing the deal as user2 failed: " + how);
        }
        boolean snack = dm.waitSnackbar("Deal approved", Duration.ofSeconds(60));
        String last = dm.snackbar(Duration.ofSeconds(1));
        System.out.println(">>> approve: " + how + " · \"Deal approved\": " + snack + (last.isEmpty() ? "" : " · last snackbar \"" + last + "\""));
        if (!snack && (last.startsWith("Couldn't") || last.contains("not an approver"))) fail("Approving was refused: \"" + last + "\"");

        dm.toolbarBack();
        dm.waitList(Duration.ofSeconds(15));
        dm.tapBucket("Pending");
        boolean left = false;
        for (int i = 0; i < 8 && !left; i++) {
            dm.waitList(Duration.ofSeconds(5));
            left = dm.rowOf(crew.name(), crew.designation()) == null;
            if (!left) {
                dm.pullToRefresh();
                pause(2500);
            }
        }
        Row after = myDealRow(phone("user1"), "Approved|Active", Duration.ofSeconds(60));
        System.out.println(">>> user1's deal now: " + after + " · left Pending: " + left);
        assertNotNull(after, "user1's deal should still be on My Deal");
        assertTrue(after.status().matches("Approved|Active"), "user1's deal should read Approved or Active, reads " + after.status());
        approved = true;
        assertTrue(left, crew.name() + "'s deal is still in user2's Pending bucket");
        if ("Active".equals(after.status())) {
            DealMemoPage cm = openMyDeal(phone("user1"));
            assertFalse(cm.completeYourDetailsShown(), "An Active deal no longer offers \"Complete Your Details\"");
        }
        screenshot("deal-memo-approved");
    }

    @Test
    @Order(11)
    @DisplayName("ADM-13 · Audit Trail (user2): a queue row's History icon → \"Audit Trail\", the deal number as subtitle, its entries or \"No history yet\"; the deal page's toolbar \"History\" opens the same; nothing changes")
    void auditTrail() {
        Phone a = phone("user2");
        DealMemoPage dm = queue(a);
        DeviceUser crew = phone("user1").who();
        String name = null;
        for (String b : approved ? new String[]{"Approved", "Pending", "Rejected"} : new String[]{"Pending", "Approved", "Rejected"}) {
            dm.tapBucket(b);
            dm.waitList(Duration.ofSeconds(10));
            if (dm.rowOf(crew.name(), crew.designation()) != null) {
                name = crew.name();
                break;
            }
            if (!dm.crewNames().isEmpty()) {
                name = dm.crewNames().get(0);
                break;
            }
        }
        if (name == null) {
            // 24 Nov r13: Pending (0) / Approved (0) / Rejected (0): user1's deal went straight to Active when user2 approved it,
            // so no bucket lists it. The same Audit Trail opens from All Deals (the coordinator's list, user2 with two phones).
            System.out.println(">>> user2's Approval Queue is empty in every bucket: Audit Trail read from All Deals instead");
            dm = allDeals(coordinator());
            dm.search(crew.name());
            dm.waitList(Duration.ofSeconds(15));
            if (dm.rowOf(crew.name(), crew.designation()) != null) name = crew.name();
        }
        assertTrue(name != null, "No deal in user2's Approval Queue (every bucket at 0) or All Deals to read the history of");
        assertTrue(dm.openRowHistory(name), "The row's History icon should open \"Audit Trail\". Screen: " + dm.describeScreen());
        List<String> trail = dm.auditTrail();
        System.out.println(">>> Audit Trail (" + name + "): " + trail);
        dm.back();
        // The deal number reads "DM-022686" (24 Nov r10), with no "#" in front on this build.
        assertTrue(trail.get(0).matches("subtitle=#?(DM|DRFT)-[\\w-]+.*") || trail.get(0).contains(name),
                "The subtitle is the deal number: " + trail.get(0));
        assertTrue(trail.size() > 1, "Entries or \"No history yet\" expected: " + trail);
        assertTrue(dm.openRow(name, null), "The row should open the deal page");
        assertTrue(dm.historyIconShown(), "The deal page from the queue has the toolbar \"History\" icon");
        assertTrue(dm.openPageHistory(), "The toolbar \"History\" should open \"Audit Trail\"");
        List<String> page = dm.auditTrail();
        System.out.println(">>> page Audit Trail: " + page);
        dm.back();
        assertTrue(page.size() > 1, "Entries or \"No history yet\" expected on the page's Audit Trail: " + page);
    }

    // ------------------------------------------------------------ coordinator (user3, optional, read-only)

    /**
     * Ends user1's Time Card deal once Time Card and Payroll are done (user, 24 Nov via the parent session: "Yes, turn them
     * on"): the web sends the DM-66 notice with yesterday as the last pay day, and the server's daily job deactivates the deal,
     * which frees user1 for SEED / ADM-06 / ADM-10's new deal the next day. Only deals named in zillit.endDealRefs.
     */
    @Test
    @Order(97)
    @DisplayName("END · user1's Time Card deal gets its end-of-contract notice (last pay day yesterday); the daily job deactivates it")
    void endTimecardDeal() {
        requireDataChanges("sends user1's Time Card deal its notice (the daily job then deactivates it)");
        String refs = com.zillit.automation.core.Config.get("zillit.endDealRefs");
        if (refs.isBlank()) {
            // Ending a deal is opt-in: only a deal named in zillit.endDealRefs gets its notice.
            System.out.println(">>> END: zillit.endDealRefs is empty — no deal ended (opt-in)");
            return;
        }
        DeviceUser crew = phone("user1").who();
        for (String ref : refs.split("[,\\s]+")) {
            if (ref.isBlank()) continue;
            List<Object> r = web("deal-memo", "END · notice for " + ref,
                    new WebSteps.Step("sendNoticeFor", List.of(WebSteps.person(crew), ref), true, "./crew-deal.mjs"));
            Map<?, ?> m = !r.isEmpty() && r.get(0) instanceof Map<?, ?> x ? x : Map.of();
            System.out.println(">>> notice for " + ref + ": " + m);
            assertTrue(Boolean.TRUE.equals(m.get("ok")), "The notice for " + ref + " wasn't sent: " + m.get("said") + " · row " + m.get("row"));
        }
        // What user1's My Deal shows after the notice (25 Nov: the web Crew DOOD kit's CD-28 had already sent it): kept as
        // evidence, nothing asserted (no Android case covers the notice on the crew's phone).
        try {
            DealMemoPage cm = openMyDeal(phone("user1"));
            System.out.println(">>> user1's My Deal after the notice: " + cm.screenTextsScrolled(4));
            screenshot("deal-memo-my-deal-after-notice");
        } catch (AssertionError | RuntimeException e) {
            System.out.println(">>> user1's My Deal not read: " + String.valueOf(e.getMessage()).split("\\n")[0]);
        }
    }

    @Test
    @Order(12)
    @DisplayName("ADM-14 · All Deals (user3): user1's row found with spaces and another case; \"Filter & Sort\" → \"Awaiting Approval\" / \"Issued to Crew\" narrow the list; the \"Approved\" chip lists Active rows; the row's \"Chase\" / Delete / History looked at, never pressed")
    void allDealsList() {
        Phone u3 = coordinator();
        DealMemoPage dm = allDeals(u3);
        DeviceUser crew = phone("user1").who();
        System.out.println(">>> All Deals banners: " + dm.allDealsBanners());
        dm.search("  " + crew.name().toUpperCase() + "  ");
        Row r = dm.rowOf(crew.name(), crew.designation());
        assertNotNull(r, "Search \"  " + crew.name().toUpperCase() + "  \" should find " + crew.name() + " (trimmed, any case). Screen: "
                + dm.describeScreen());
        System.out.println(">>> user1's row: " + r + " · actions " + dm.rowActions(crew.name()));
        if ("Issued".equals(r.status())) {
            assertTrue(dm.rowActions(crew.name()).stream().anyMatch(x -> x.startsWith("Chase")), "An Issued row offers \"Chase\" (not pressed)");
        }
        dm.search("");
        List<String> soft = new ArrayList<>();
        Map<String, String> chipToStatus = new LinkedHashMap<>();
        chipToStatus.put("Awaiting Approval", "Awaiting Approval");
        chipToStatus.put("Issued to Crew", "Issued");
        chipToStatus.put("Approved", "Active");
        for (Map.Entry<String, String> e : chipToStatus.entrySet()) {
            assertTrue(dm.applyStatusFilter(e.getKey()), "Filter & Sort → \"" + e.getKey() + "\" → Apply");
            dm.waitList(Duration.ofSeconds(15));
            List<String> st = dm.statuses();
            System.out.println(">>> filter \"" + e.getKey() + "\": " + (st.isEmpty() ? dm.emptyText() : st));
            if (!st.stream().allMatch(e.getValue()::equals)) {
                soft.add("\"" + e.getKey() + "\" lists " + st + " (only " + e.getValue() + " expected"
                        + ("Approved".equals(e.getKey()) ? "; Android's chip filters status active" : "") + ")");
            }
            if (st.isEmpty()) assertTrue(dm.emptyText().startsWith("No deals match") || !dm.emptyText().isEmpty(), "An empty filter says so");
            dm.resetFilter();
            dm.waitList(Duration.ofSeconds(10));
        }
        screenshot("deal-memo-all-deals");
        assertTrue(soft.isEmpty(), String.join("; ", soft));
    }

    @Test
    @Order(13)
    @DisplayName("ADM-15 · Notices (user3): \"NOTICES\" with its groups (\"Deactivated\", \"With Notice Period\", \"Without Notice Period\") or \"No deal memos yet.\", and \"Notice Template\"; nothing sent")
    void notices() {
        Phone u3 = coordinator();
        DealMemoPage dm = menu(u3);
        requireRole(dm.menuRows().contains("Notices"), u3.slot + " (" + u3.who().name() + ") has no \"Notices\" (Deal Memo Posting or the Accounts department)");
        assertTrue(dm.openMenuRow("Notices", "NOTICES"), "\"Notices\" should open \"NOTICES\". Screen: " + dm.describeScreen());
        List<String> t = dm.noticesTexts();
        System.out.println(">>> Notices: " + t);
        boolean groups = t.stream().anyMatch(x -> x.matches("(?i)(Deactivated|With Notice Period|Without Notice Period).*"));
        assertTrue(groups || t.contains("No deal memos yet."), "Notice groups or \"No deal memos yet.\" expected: " + t);
        if (groups) {
            assertTrue(t.stream().anyMatch(x -> x.contains("Notice Template")), "\"Notice Template\" expected: " + t);
        }
    }

    @Test
    @Order(14)
    @DisplayName("ADM-17 · \"Create Deal Memo\" (user3): the gate offers \"Union\" / \"Non-Union\" (or \"Set up Deal Memo first\" / \"Open Deal Memo Setup\"); closed without choosing (the editor autosaves real drafts)")
    void createGate() {
        Phone u3 = coordinator();
        DealMemoPage dm = allDeals(u3);
        assertTrue(dm.fabShown(), "\"Create Deal Memo\" expected in All Deals");
        List<String> gate = dm.openCreateGate();
        System.out.println(">>> Create gate: " + gate);
        dm.closeCreateGate();
        assertTrue(gate.containsAll(List.of("Union", "Non-Union")) || gate.contains("Set up Deal Memo first"),
                "The gate should offer Union / Non-Union (or \"Set up Deal Memo first\"): " + gate);
        assertTrue(dm.waitToolbarTitle("ALL DEALS", Duration.ofSeconds(5)), "Back on All Deals with nothing created. Screen: " + dm.describeScreen());
    }

    @Test
    @Order(15)
    @DisplayName("ADM-18 · \"Edit\" on user1's approved / live deal (user3): Approved → \"Edit deal memo\" lists \"Edit Deal Memo\" and \"Update Non-Union Pay Breakdown\", closed unchosen; Active → \"Edit\" offered but not tapped (a single amendment would open straight away); nothing is amended")
    void editMenu() {
        Phone u3 = coordinator();
        DealMemoPage dm = allDeals(u3);
        DeviceUser crew = phone("user1").who();
        dm.search(crew.name());
        Row r = dm.rowOf(crew.name(), crew.designation());
        assertTrue(r != null && r.status().matches("Approved|Active"), "user1's deal is " + (r == null ? "not listed" : r.status())
                + " — ADM-18 needs it Approved or Active (ADM-10 / ADM-11)");
        assertTrue(dm.openRow(crew.name(), crew.designation()), "user1's row should open the deal page");
        assertTrue(dm.waitFooter("Edit", Duration.ofSeconds(30)), "A posting user gets \"Edit\" on a " + r.status() + " deal. Footer: " + dm.footer());
        System.out.println(">>> footer on " + r.status() + ": " + dm.footer());
        if (dm.footer().contains("Activate")) {
            System.out.println("!!! FINDING: Android still offers \"Activate\" on an Approved deal (web DM-49 dropped it)");
        }
        if ("Active".equals(r.status())) {
            System.out.println(">>> Active: \"Edit\" not tapped — with one amendment available it opens its editor at once");
            return;
        }
        assertTrue(dm.tapFooter("Edit"), "\"Edit\" should be tappable");
        List<String> opts = dm.editMenuOptions();
        System.out.println(">>> Edit deal memo: " + opts);
        if (opts.isEmpty() && !dm.toolbarTitle().equalsIgnoreCase("DEAL MEMO")) {
            dm.back();
            fail("\"Edit\" opened an editor instead of the \"Edit deal memo\" menu (" + dm.toolbarTitle() + ") — left at once");
        }
        dm.back();
        assertTrue(opts.contains("Edit Deal Memo") && opts.contains("Update Non-Union Pay Breakdown"),
                "Approved, Non-Union: \"Edit Deal Memo\" and \"Update Non-Union Pay Breakdown\" expected: " + opts);
    }

    // ------------------------------------------------------------ SWEEP (web)

    @Test
    @Order(99)
    @DisplayName("SWEEP · On the web: user3's Deal Memo rights put back as SEED found them (user1's deal, signatures, Viewing and the department's levels are kept, as on iOS)")
    void sweep() {
        requireDataChanges("puts user3's Deal Memo rights back on the web");
        Object recs = KitState.read(KIT).get("rightsBefore");
        if (!(recs instanceof List<?> l) || l.isEmpty()) {
            System.out.println(">>> nothing recorded: nothing to put back");
            return;
        }
        List<Object> out = web(WEB_KIT, "SWEEP · rights back", from("./rights.mjs", "restore", l));
        System.out.println(">>> SWEEP: " + out);
        KitState.patch(KIT, Map.of("rightsBefore", List.of()));
    }
}
