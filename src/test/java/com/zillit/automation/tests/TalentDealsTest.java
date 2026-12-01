package com.zillit.automation.tests;

import com.zillit.automation.core.KitState;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.pages.TalentDealsPage;
import com.zillit.automation.pages.TalentDealsPage.Totals;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.zillit.automation.core.WebSteps.from;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tools → TALENT DEALS — mirrors the web kit (zillit_web/e2e/talent-deals, TD-01 … TD-12, SWEEP)
 * and the iOS kit (ios-e2e/talent-deals, ITD-01 … ITD-10) for what the Android app has. Case plan:
 * android-map-deal-memo-talent.md (ATD-nn).
 *
 * <p>Role slots (whoever is logged in on each device is that slot's user):
 * <ul>
 *   <li>user1 — writer: adds, edits and deletes the kit's contract. On Android only the tool's
 *       explicit <b>Posting</b> right lets a user write (being in Accounts or an admin doesn't), so
 *       SEED gives it on the web.</li>
 *   <li>user2 — viewer: Talent Deals <b>Viewing</b> without Posting (SEED sets it); keeps the list
 *       and the contract page open to see user1's saves arrive live; ATD-10 then takes Viewing away.</li>
 *   <li>Web (admin side, {@code tools/web-steps/rights.mjs} in the iOS kit's web session): both
 *       users' Viewing / Posting. What SEED changes is recorded in
 *       {@code ~/Downloads/zillit-e2e/android-talent-deals/kit-state.json} and put back by the SWEEP
 *       (the web kit's rule for C's rights).</li>
 * </ul>
 *
 * <p>Data (web kit decisions, user 21 Nov): the kit's contract "e2e Android Talent &lt;run&gt;" (run =
 * this kit's own counter) is created, edited and deleted in the run (ATD-05/07/08; the SWEEP
 * deletes any left over by an earlier run). The contract file is the web kit's dummy PDF, pushed to
 * the device's Download folder and picked in the system file picker; it stays in storage after the
 * delete (as on web). "Auto-generate time cards" is never ticked. ATD-02/03/04 leave their forms
 * unsaved ("Discard"). Writes need ZILLIT_ALLOW_DATA_CHANGES=true and ZILLIT_WEB_PROFILE.
 *
 * <p>Android differs: no "Set from United Kingdom" (the territory doesn't fill the currency), the
 * success messages are Toasts (not readable — the list / page are checked instead), "Delete contract"
 * sits on the contract page (web: "Remove"), and there is no address to open (TD-10/11's redirects):
 * without Viewing the Tools row is gone instead.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TalentDealsTest extends RoleSuiteTest {

    private static final String KIT = "android-talent-deals";
    private static final String WEB_KIT = "talent-deals";
    private static final List<String> GRID_TOOL = List.of("Talent Deals", "Talent Deal");
    private static final String FILE = "e2e talent contract.pdf";
    private static final String FILE_PART = "e2e talent contract";

    private String run;
    private boolean saved;
    private String ref = "";

    @Override
    protected List<Slot> slots() {
        return List.of(
                new Slot("user1", "Writer: Talent Deals Posting (SEED gives it on the web; Accounts / admin don't count on Android)"),
                new Slot("user2", "Viewer: Talent Deals Viewing without Posting (SEED sets it; the SWEEP puts it back)"));
    }

    // ------------------------------------------------------------ helpers

    /** This run's number (the kit's own counter, taken once). */
    private String run() {
        if (run == null) {
            Object n = KitState.read(KIT).get("runCounter");
            int next = (n instanceof Number num ? num.intValue() : 0) + 1;
            KitState.patch(KIT, Map.of("runCounter", next));
            run = String.valueOf(next);
        }
        return run;
    }

    private String name() {
        return "e2e Android Talent " + run();
    }

    private TalentDealsPage list(Phone p) {
        openTool(p, TalentDealsPage.TOOL_NAMES);
        TalentDealsPage td = new TalentDealsPage(p.driver);
        assertTrue(td.waitList(Duration.ofSeconds(45)), p.slot + ": Talent Deals should open on its list (\"TALENT DEALS\"). Screen: "
                + td.describeScreen());
        return td;
    }

    /** user1's list with "Add contract" (the explicit Posting right). */
    private TalentDealsPage writerList() {
        Phone w = phone("user1");
        TalentDealsPage td = list(w);
        td.waitAddContract(true, Duration.ofSeconds(seeded ? 30 : 5));
        requireRole(td.addContractShown(), w.who().name() + " has no \"Add contract\" (Talent Deals Posting)");
        return td;
    }

    private static Map<String, Object> plan(Map<String, Object> who, Map<String, Object> set) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("who", who);
        m.put("tools", GRID_TOOL);
        m.put("set", set);
        return m;
    }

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

    /** The record seed() returned for this person, or null. */
    private static Map<?, ?> recordOf(Object records, Map<String, Object> who) {
        if (records instanceof List<?> l) {
            for (Object o : l) if (o instanceof Map<?, ?> m && sameWho(m.get("who"), who)) return m;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static void noteContract(String name, boolean add) {
        Object cur = KitState.read(KIT).get("contracts");
        List<Object> list = cur instanceof List<?> l ? new ArrayList<>((List<Object>) l) : new ArrayList<>();
        list.remove(name);
        if (add) list.add(name);
        KitState.patch(KIT, Map.of("contracts", list));
    }

    /** Polls user's Tools tab until the Talent Deals row is (or isn't) listed; one relaunch half-way. */
    private boolean waitToolRow(Phone p, boolean listed, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        boolean relaunched = false;
        while (System.currentTimeMillis() < deadline) {
            p.goHome(project());
            if (TalentDealsPage.toolRowListed(p.driver) == listed) return true;
            if (!relaunched && System.currentTimeMillis() > deadline - timeout.toMillis() / 2) {
                p.relaunch();
                p.enterProject(project(), Duration.ofSeconds(90));
                relaunched = true;
            }
            pause(5000);
        }
        return false;
    }

    private static boolean near(Double v, double want) {
        return v != null && Math.abs(v - want) < 0.006;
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
    @DisplayName("SEED · On the web: user1 gets Talent Deals Viewing + Posting, user2 Viewing without Posting (recorded; the SWEEP puts both back)")
    void seed() {
        requireDataChanges("sets user1's and user2's Talent Deals rights on the web (put back by the SWEEP)");
        Phone w = phone("user1");
        Phone v = phone("user2");
        if (v.who().admin()) {
            // A project admin's grid row is locked (every right on), and user2 must be a viewer without Posting. So user2's
            // admin switch goes off for this kit (recorded; the SWEEP turns it back on), as the web kits' roles.js does
            // (24 Nov: user2 is an admin).
            Map<String, Object> off = asMapOf(web(WEB_KIT, "SEED · user2 not an admin for the run",
                    from("./profile.mjs", "setAdminOf", person("user2"), false)).get(0));
            if (Boolean.TRUE.equals(off.get("before")) && !(KitState.read(KIT).get("user2Admin") instanceof Map<?, ?>)) {
                KitState.patch(KIT, Map.of("user2Admin", Map.of("who", person("user2"), "was", true)));
            }
            System.out.println(">>> web: user2 admin off: " + off + " · on the phone after a relaunch: " + v.refreshIdentity(project()));
        }
        Map<String, Object> writer = person("user1");
        Map<String, Object> viewer = person("user2");
        List<Object> res = web(WEB_KIT, "SEED · rights", from("./rights.mjs", "seed", List.of(
                plan(writer, Map.of("Viewing", true, "Posting", true)),
                plan(viewer, Map.of("Viewing", true, "Posting", false)))));
        Object records = res.isEmpty() ? null : res.get(0);
        KitState.patch(KIT, Map.of("rightsBefore", mergeRecords(KitState.read(KIT).get("rightsBefore"), records)));
        System.out.println(">>> SEED rights: " + records + " · user1 = " + w.who() + " · user2 = " + v.who());
        Map<?, ?> vr = recordOf(records, viewer);
        assertTrue(vr != null && vr.get("before") != null, viewer.get("name")
                + " has no Talent Deals row in the permission grid (a project admin): user2 must be a viewer whose Posting can be off");
        Object after = vr.get("after");
        assertTrue(after instanceof Map<?, ?> am && Boolean.TRUE.equals(am.get("Viewing")) && !Boolean.TRUE.equals(am.get("Posting")),
                "user2 should end with Viewing on and Posting off, has " + after);
        Map<?, ?> wr = recordOf(records, writer);
        if (wr != null && wr.get("after") instanceof Map<?, ?> wa) {
            assertTrue(Boolean.TRUE.equals(wa.get("Posting")), "user1 should end with Posting on, has " + wa);
        } else {
            System.out.println(">>> user1 is a project admin (no grid row): Android writes only with the server's Posting for them");
        }
        assertTrue(waitToolRow(w, true, Duration.ofSeconds(120)), w.who().name() + " has no Talent Deals row in Tools after SEED");
        assertTrue(waitToolRow(v, true, Duration.ofSeconds(120)), v.who().name() + " has no Talent Deals row in Tools after SEED");
        seeded = true;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMapOf(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    // ------------------------------------------------------------ read-only

    @Test
    @Order(1)
    @DisplayName("ATD-01 · The list (user1): \"TALENT DEALS\", \"Search name, reference, contract\", chips \"All  n\" … \"Others  n\", \"N CONTRACTS\", \"Add contract\"; a search that finds nothing → \"No talents match that search.\"")
    void listScreen() {
        TalentDealsPage td = writerList();
        List<String> chips = td.chips();
        System.out.println(">>> chips " + chips + " · caption '" + td.caption() + "' · hint '" + td.searchHint() + "'");
        assertTrue(td.hasText("Talent Deals", Duration.ofSeconds(2)), "Heading \"Talent Deals\"");
        assertEquals(TalentDealsPage.SEARCH_HINT, td.searchHint(), "Search hint");
        for (String c : new String[]{"All", "Director", "Cast", "Producer", "Others"}) {
            assertTrue(chips.stream().anyMatch(x -> x.startsWith(c + "  ")), "Chip \"" + c + "  n\" expected, got " + chips);
        }
        boolean empty = td.hasText(TalentDealsPage.NO_CONTRACTS, Duration.ofSeconds(1));
        assertTrue(td.caption().matches("(?i)\\d+ contracts?") || empty, "Caption \"N CONTRACTS\" expected. Screen: " + td.describeScreen());
        td.search("zz e2e nobody " + (System.currentTimeMillis() % 1000));
        boolean none = td.hasText(empty ? TalentDealsPage.NO_CONTRACTS : TalentDealsPage.NO_MATCH, Duration.ofSeconds(5));
        td.search("");
        assertTrue(none, "A search that finds nothing says \"" + TalentDealsPage.NO_MATCH + "\"");
        screenshot("talent-list");
    }

    @Test
    @Order(2)
    @DisplayName("ATD-02 · The role picker (user1): \"Pick one\" / \"Which kind of talent is this contract for?\", Director / Cast / Producer / Add; \"Continue\" off until a role is picked; \"Add\" → \"Name the role\"; Cast → \"NEW CONTRACT\", \"Talent Deals / Cast\", \"New Cast contract\"; left unsaved")
    void rolePicker() {
        TalentDealsPage td = writerList();
        assertTrue(td.openRolePicker(), "\"Add contract\" should open \"Pick one\". Screen: " + td.describeScreen());
        assertTrue(td.hasText("Which kind of talent is this contract for?", Duration.ofSeconds(2)), "The picker's subtitle");
        for (String r : new String[]{"Director", "Cast", "Producer", "Add"}) {
            assertTrue(td.hasText(r, Duration.ofSeconds(2)), "Role \"" + r + "\" expected");
        }
        boolean offBefore = !td.continueEnabled();
        boolean own = td.tapAddOwnRole();
        assertTrue(td.tapText("Cast"), "Cast should be pickable");
        boolean onAfter = td.continueEnabled();
        assertTrue(td.tapText("Continue"), "Continue should be tappable");
        assertTrue(td.waitForm(Duration.ofSeconds(20)), "Continue should open \"NEW CONTRACT\". Screen: " + td.describeScreen());
        boolean crumb = td.hasText("Talent Deals / Cast", Duration.ofSeconds(3));
        boolean heading = td.hasText("New Cast contract", Duration.ofSeconds(2));
        td.leaveDiscarding();
        System.out.println(">>> Continue off before a role: " + offBefore + " · \"Name the role\": " + own + " · on after Cast: " + onAfter);
        assertTrue(offBefore, "\"Continue\" must be off before a role is picked");
        assertTrue(own, "\"Add\" should turn into a \"Name the role\" field");
        assertTrue(onAfter, "\"Continue\" should be on once Cast is picked");
        assertTrue(crumb && heading, "The form reads \"Talent Deals / Cast\" and \"New Cast contract\"");
    }

    @Test
    @Order(3)
    @DisplayName("ATD-03 · An empty Cast form (user1): \"Save contract\" → \"6 fields need attention\" (7 without a default currency) with \"Enter a name\", \"Attach the contract\", \"Enter the fee\", \"Select the territory\", \"Select the union\", \"Choose escrowed or first day payment\"; United Kingdom doesn't set the currency; Back → \"Discard changes?\" → \"Discard\"")
    void emptyForm() {
        TalentDealsPage td = writerList();
        assertTrue(td.startContract("Cast"), "Add contract → Cast → Continue should open the form. Screen: " + td.describeScreen());
        String currency = td.currencyText();
        String r = td.save();
        List<String> errs = td.errorsShown();
        System.out.println(">>> save on an empty form: " + r + " · messages " + errs + " · currency '" + currency + "'");
        assertFalse("closed".equals(r), "An empty contract must not be saved");
        boolean blankCurrency = currency.equals("Select") || currency.isEmpty();
        assertEquals((blankCurrency ? 7 : 6) + " fields need attention", r, "The alert line");
        List<String> missing = new ArrayList<>();
        for (String m : new String[]{"Enter a name", "Attach the contract", "Enter the fee", "Select the territory", "Select the union",
                "Choose escrowed or first day payment"}) {
            if (!errs.contains(m)) missing.add(m);
        }
        assertTrue(td.pick("Select the territory", "United Kingdom"), "Territory → United Kingdom should be pickable");
        String after = td.currencyText();
        System.out.println(">>> currency after United Kingdom: '" + after + "'");
        assertTrue(td.leaveDiscarding(), "Back should ask \"Discard changes?\" and leave on \"Discard\"");
        assertTrue(missing.isEmpty(), "Field messages missing: " + missing);
        if (blankCurrency) assertEquals("Select", after, "Android: picking United Kingdom leaves the currency blank (web sets GBP)");
    }

    @Test
    @Order(4)
    @DisplayName("ATD-04 · Withholding maths (user1, nothing saved): fee 10,000 + Per diem 1,000 (taxable, gross up), Accommodation 500 (taxable), Travel 200 (not taxable) → 20%: Tax due 2,350.00 / Cost to production 11,950.00 / Net to talent 9,600.00; 10% pre-authorised: 1,161.11 / 11,811.11 / 10,650.00; Amount 2,000: 2,000.00 / 11,700.00 / 9,700.00; none: 11,700.00 / 11,700.00")
    void withholdingMaths() {
        TalentDealsPage td = writerList();
        assertTrue(td.startContract("Cast"), "The Cast form should open");
        assertTrue(td.typeUnder("Total fee *", "10000"), "Total fee should take 10000");
        assertTrue(td.setTick("Click here if withholding tax applies", true), "Withholding should tick");
        assertTrue(td.typeUnder("Rate % *", "20"), "Rate % should take 20");
        assertTrue(td.tickExpenses(), "\"Click here if expenses are paid alongside the fee\" should open \"Add expense\"");
        assertTrue(td.addExpense("Per diem", "1000", true, true), "Per diem 1,000 (taxable, gross up). Screen: " + td.describeScreen());
        assertTrue(td.addExpense("Accommodation", "500", true, false), "Accommodation 500 (taxable)");
        assertTrue(td.addExpense("Travel", "200", false, false), "Travel 200 (not taxable)");
        Map<String, Totals> out = new LinkedHashMap<>();
        out.put("20%", td.totals());

        assertTrue(td.setTick("Click here if a reduced rate has been pre-authorised", true), "Pre-authorised should tick");
        assertTrue(td.typeUnder("Authorised rate % *", "10"), "Authorised rate % should take 10");
        out.put("10% pre-authorised", td.totals());

        assertTrue(td.setTick("Click here if a reduced rate has been pre-authorised", false), "Pre-authorised should untick");
        assertTrue(td.scrollToText("Amount") && td.tapText("Amount"), "\"Withholding as\" → \"Amount\"");
        assertTrue(td.typeUnderPrefix("Amount (", "2000"), "Amount should take 2000");
        out.put("Amount 2,000", td.totals());

        assertTrue(td.setTick("Click here if withholding tax applies", false), "Withholding should untick");
        out.put("none", td.totals());
        screenshot("talent-totals");
        td.leaveDiscarding();

        Map<String, double[]> want = new LinkedHashMap<>();
        want.put("20%", new double[]{2350, 11950, 9600});
        want.put("10% pre-authorised", new double[]{1161.11, 11811.11, 10650});
        want.put("Amount 2,000", new double[]{2000, 11700, 9700});
        want.put("none", new double[]{Double.NaN, 11700, 11700});
        List<String> wrong = new ArrayList<>();
        for (Map.Entry<String, double[]> e : want.entrySet()) {
            Totals t = out.get(e.getKey());
            double[] w = e.getValue();
            System.out.println(">>> " + e.getKey() + ": tax " + t.tax() + ", cost " + t.cost() + ", net " + t.net());
            if (!Double.isNaN(w[0])) {
                boolean taxOk = near(t.tax(), w[0]) || (t.tax() == null && t.cost() != null && t.net() != null && near(t.cost() - t.net(), w[0]));
                if (t.tax() == null) System.out.println("!!! " + e.getKey() + ": the Tax due cell wasn't readable; checked cost − net instead");
                if (!taxOk) wrong.add(e.getKey() + " tax " + t.tax() + " (want " + w[0] + ")");
            }
            if (!near(t.cost(), w[1])) wrong.add(e.getKey() + " cost " + t.cost() + " (want " + w[1] + ")");
            if (!near(t.net(), w[2])) wrong.add(e.getKey() + " net " + t.net() + " (want " + w[2] + ")");
        }
        assertTrue(wrong.isEmpty(), "Totals differ from the web kit's test vectors: " + wrong);
    }

    // ------------------------------------------------------------ the kit's contract (created, edited, deleted)

    @Test
    @Order(5)
    @DisplayName("ATD-05 · user1 saves a Cast contract (\"e2e Android Talent <run>\", the dummy PDF, United Kingdom, SAG, GBP, 12,000, fully escrowed, salary only, weekly Prep 50% + Shoot 50%, Per diem 500): it's listed with \"Weekly · 2 tranches\"; user2's open list shows it without a refresh")
    void saveContract() {
        requireDataChanges("creates the kit's Talent contract (deleted by ATD-08 / the SWEEP)");
        Phone v = phone("user2");
        TalentDealsPage vl = list(v);
        TalentDealsPage td = writerList();
        String name = name();
        assertTrue(td.startContract("Cast"), "The Cast form should open");
        assertTrue(td.typeUnder("Name *", name), "Name should take " + name);
        String push = TalentDealsPage.pushToDownloads(phone("user1").udid, TalentDealsPage.contractPdf(), FILE);
        System.out.println(">>> pushed the contract PDF: " + push);
        String upload = td.pickContractFile(FILE_PART);
        assertEquals("", upload, "The contract file should be picked and uploaded");
        assertTrue(td.pick("Select the territory", "United Kingdom"), "Territory → United Kingdom");
        assertTrue(td.hasText("Select union…", Duration.ofSeconds(20)), "The unions for Cast in the United Kingdom should load. Screen: "
                + td.describeScreen());
        assertTrue(td.pick("Select union…", "SAG"), "Union → SAG");
        String currency = td.ensureCurrency("GBP");
        assertTrue(currency.contains("GBP"), "Currency GBP expected, got '" + currency + "'");
        assertTrue(td.typeUnder("Total fee *", "12000"), "Total fee should take 12000");
        assertTrue(td.setTick("Click here if fully escrowed", true), "Fully escrowed should tick");
        assertTrue(td.setTick("Click here if only salary", true), "Only salary should tick");
        assertTrue(td.setTick("Click here if payment has to be made weekly basis per contract", true), "Weekly should tick (seeds a Prep tranche)");
        assertTrue(td.editTranchePct("Prep", "50"), "Prep → Rate % 50 → Save tranche. Screen: " + td.describeScreen());
        assertTrue(td.addTranchePct("50"), "+ Add → Shoot → Rate % 50 → Add tranche. Screen: " + td.describeScreen());
        assertTrue(td.hasText("Fully allocated", Duration.ofSeconds(3)), "The tranches should read \"Fully allocated\"");
        assertTrue(td.tickExpenses(), "Expenses should tick and open \"Add expense\"");
        assertTrue(td.addExpense("Per diem", "500", true, false), "Per diem 500");
        Boolean timeCards = td.ticked("Auto-generate time cards");
        assertFalse(Boolean.TRUE.equals(timeCards), "\"Auto-generate time cards\" stays unticked (web decision)");
        String r = td.save();
        System.out.println(">>> save → " + r);
        if (!"closed".equals(r)) {
            List<String> errs = td.errorsShown();
            td.leaveDiscarding();
            fail("\"Save contract\" didn't save: " + r + " " + errs);
        }
        saved = true;
        noteContract(name, true);
        assertTrue(td.waitList(Duration.ofSeconds(20)), "Back on the list after saving");
        td.search(name);
        assertTrue(td.listed(name, Duration.ofSeconds(10)), "user1's list should show " + name);
        List<String> row = td.rowTexts(name);
        System.out.println(">>> row: " + row);
        boolean live = vl.listed(name, Duration.ofSeconds(20));
        System.out.println(">>> user2's open list shows it live: " + live);
        assertTrue(row.contains("Weekly · 2 tranches"), "The row reads \"Weekly · 2 tranches\": " + row);
        assertTrue(row.stream().anyMatch(t -> t.contains(FILE_PART)), "The row shows the contract file: " + row);
        assertTrue(live, "user2's open list didn't show the new contract without a refresh");
    }

    @Test
    @Order(6)
    @DisplayName("ATD-06 · The contract page (user1): toolbar \"TC-…\", the name, \"Cast\", \"Uploaded\", United Kingdom, SAG, 12,000.00, \"Fully escrowed\", \"Salary only\", Weekly basis \"Yes\", Prep / Shoot, Per diem; \"Edit contract\" / \"Delete contract\"")
    void contractPage() {
        requireDataChanges("reads the kit's contract saved by ATD-05");
        assertTrue(saved, "The kit's contract wasn't saved (ATD-05)");
        TalentDealsPage td = writerList();
        String name = name();
        td.search(name);
        assertTrue(td.openRow(name), name + " should open its page. Screen: " + td.describeScreen());
        ref = td.reference();
        List<String> page = td.pageTexts();
        System.out.println(">>> " + ref + ": " + page);
        List<String> missing = new ArrayList<>();
        for (String want : new String[]{name, "Cast", "Uploaded", "United Kingdom", "SAG", "12,000.00", "Fully escrowed", "Salary only",
                "Weekly basis", "Prep", "Shoot", "Per diem", "Payment Tranche"}) {
            if (page.stream().noneMatch(t -> t.contains(want))) missing.add(want);
        }
        assertTrue(td.editShown() && td.deleteShown(), "user1 (Posting) sees \"Edit contract\" and \"Delete contract\"");
        td.toolbarBack();
        assertTrue(ref.startsWith("TC-"), "The toolbar reads the TC- reference, got '" + ref + "'");
        assertTrue(missing.isEmpty(), "The page doesn't show " + missing);
    }

    @Test
    @Order(7)
    @DisplayName("ATD-07 · Edit (user1): \"Edit contract\" → Total fee 13,500 → \"Save contract\" → the page reads 13,500.00; user2's open page follows without a reload and has no \"Edit contract\"")
    void editFee() {
        requireDataChanges("edits the kit's contract's fee");
        assertTrue(saved, "The kit's contract wasn't saved (ATD-05)");
        String name = name();
        Phone v = phone("user2");
        TalentDealsPage vp = list(v);
        vp.search(name);
        assertTrue(vp.openRow(name), "user2 should open " + name + ". Screen: " + vp.describeScreen());
        boolean viewerEdit = vp.editShown();

        TalentDealsPage td = writerList();
        td.search(name);
        assertTrue(td.openRow(name), name + " should open on user1");
        assertTrue(td.openEdit(), "\"Edit contract\" should open \"EDIT CONTRACT\"");
        assertTrue(td.typeUnder("Total fee *", "13500"), "Total fee should take 13500");
        String r = td.save();
        System.out.println(">>> save → " + r);
        if (!"closed".equals(r)) {
            td.leaveDiscarding();
            fail("\"Save contract\" didn't save the edit: " + r);
        }
        assertTrue(td.waitContractPage(Duration.ofSeconds(20)), "Back on the contract page");
        List<String> page = td.pageTexts();
        boolean live = false;
        for (int i = 0; i < 20 && !live; i++) {
            live = vp.screenTexts().stream().anyMatch(t -> TalentDealsPage.plain(t).contains("13,500.00"));
            if (!live) pause(1000);
        }
        System.out.println(">>> user1's page has 13,500.00: " + page.stream().anyMatch(t -> t.contains("13,500.00"))
                + " · user2's page live: " + live + " · user2 has Edit: " + viewerEdit);
        assertTrue(page.stream().anyMatch(t -> t.contains("13,500.00")), "user1's page should read 13,500.00: " + page);
        assertFalse(viewerEdit, "user2 (Viewing only) must not have \"Edit contract\"");
        assertTrue(live, "user2's open page didn't show 13,500.00 without a reload");
    }

    @Test
    @Order(8)
    @DisplayName("ATD-11 · Viewing only (user2): the list has no \"Add contract\"; a contract's page has no \"Edit contract\" / \"Delete contract\"")
    void viewOnly() {
        Phone v = phone("user2");
        TalentDealsPage vl = list(v);
        vl.waitAddContract(false, Duration.ofSeconds(seeded ? 20 : 3));
        boolean fab = vl.addContractShown();
        requireRole(!fab, v.who().name() + " has \"Add contract\" — user2 must have Talent Deals Viewing without Posting");
        String target = saved ? name() : null;
        if (target != null) vl.search(target);
        boolean opened = target != null ? vl.openRow(target) : false;
        if (!opened) {
            System.out.println(">>> no kit contract to open" + (target == null ? "" : " (" + target + " not found)") + ": list checked only");
            assertFalse(fab, "No \"Add contract\" for a viewer");
            return;
        }
        boolean edit = vl.editShown();
        boolean delete = vl.deleteShown();
        vl.toolbarBack();
        assertFalse(edit || delete, "A viewer's contract page has no \"Edit contract\" / \"Delete contract\"");
    }

    @Test
    @Order(9)
    @DisplayName("ATD-08 · Search (user1) finds the contract by name, \"TC-…\" reference and file name; \"Delete contract\" → \"Delete contract?\" / \"<name>'s contract will be removed from Talent Deals.\" → \"Delete\": gone; user2's open list drops it live")
    void searchAndDelete() {
        requireDataChanges("deletes the kit's contract");
        assertTrue(saved, "The kit's contract wasn't saved (ATD-05)");
        String name = name();
        Phone v = phone("user2");
        TalentDealsPage vl = list(v);
        vl.search(name);
        boolean viewerSees = vl.listed(name, Duration.ofSeconds(5));

        TalentDealsPage td = writerList();
        Map<String, String> found = new LinkedHashMap<>();
        for (String[] q : new String[][]{{"name", name}, {"reference", ref}, {"file", FILE_PART}}) {
            if (q[1] == null || q[1].isEmpty()) {
                found.put(q[0], "no reference read");
                continue;
            }
            td.search(q[1]);
            found.put(q[0], td.listed(name, Duration.ofSeconds(4)) ? "found" : "NOT found");
        }
        td.search(name);
        assertTrue(td.openRow(name), name + " should open its page");
        String msg = td.deleteContract();
        System.out.println(">>> search " + found + " · delete dialog \"" + msg + "\"");
        assertFalse(msg.isEmpty(), "\"Delete contract\" should ask \"Delete contract?\"");
        assertTrue(td.waitList(Duration.ofSeconds(20)), "The page should close back to the list after Delete");
        td.search(name);
        boolean gone = td.waitGone(name, Duration.ofSeconds(10));
        if (gone) {
            saved = false;
            noteContract(name, false);
        }
        boolean dropped = !viewerSees || vl.waitGone(name, Duration.ofSeconds(20));
        assertEquals(name + "'s contract will be removed from Talent Deals.", msg, "The delete message");
        assertTrue(gone, name + " is still listed after Delete");
        assertEquals("found", found.get("name"), "Search by name");
        if (!ref.isEmpty()) assertEquals("found", found.get("reference"), "Search by the TC- reference " + ref);
        assertEquals("found", found.get("file"), "Search by the file name");
        assertTrue(dropped, "user2's open list still shows " + name);
    }

    @Test
    @Order(10)
    @DisplayName("ATD-10 · Without Viewing (user2, set on the web): no \"Talent Deals\" row in Tools (the SWEEP puts the right back)")
    void withoutViewing() {
        requireDataChanges("takes user2's Talent Deals Viewing away on the web (the SWEEP puts it back)");
        Phone v = phone("user2");
        Map<String, Object> viewer = person("user2");
        // Record first if SEED didn't (an earlier run's record keeps the true "before").
        List<Object> res = web(WEB_KIT, "ATD-10 · user2 Viewing off", from("./rights.mjs", "seed", List.of(
                plan(viewer, Map.of("Viewing", false, "Posting", false)))));
        Object records = res.isEmpty() ? null : res.get(0);
        KitState.patch(KIT, Map.of("rightsBefore", mergeRecords(KitState.read(KIT).get("rightsBefore"), records)));
        Map<?, ?> r = recordOf(records, viewer);
        assertTrue(r != null && r.get("before") != null, viewer.get("name") + " is a project admin (no grid row): Viewing can't be taken away");
        System.out.println(">>> user2 rights: " + r.get("before") + " → " + r.get("after"));
        assertTrue(waitToolRow(v, false, Duration.ofSeconds(120)), v.who().name()
                + " still has a \"Talent Deals\" row in Tools 2 min after losing Viewing");
        screenshot("talent-no-viewing");
    }

    // ------------------------------------------------------------ SWEEP

    @Test
    @Order(99)
    @DisplayName("SWEEP · user1 deletes any \"e2e Android Talent …\" contract left on the list; on the web, both users' Talent Deals rights go back as SEED found them")
    void sweep() {
        requireDataChanges("deletes leftover kit contracts and puts the Talent Deals rights back");
        List<String> done = new ArrayList<>();
        try {
            TalentDealsPage td = list(phone("user1"));
            if (td.waitAddContract(true, Duration.ofSeconds(10))) {
                for (int i = 0; i < 10; i++) {
                    td.search("e2e Android Talent");
                    String left = td.firstTextMatching("^e2e Android Talent \\S+$");
                    if (left.isEmpty()) break;
                    if (!td.openRow(left)) {
                        done.add(left + ": couldn't open");
                        break;
                    }
                    String msg = td.deleteContract();
                    td.waitList(Duration.ofSeconds(20));
                    td.search(left);
                    boolean gone = td.waitGone(left, Duration.ofSeconds(10));
                    done.add(left + ": " + (gone ? "deleted" : "NOT deleted (" + msg + ")"));
                    if (gone) noteContract(left, false);
                    else break;
                }
            } else {
                done.add("user1 has no Posting now: leftover contracts not deleted on Android");
            }
        } catch (org.opentest4j.TestAbortedException | AssertionError e) {
            done.add("leftover contracts not checked on user1: " + e.getMessage());
        }
        Object recs = KitState.read(KIT).get("rightsBefore");
        if (recs instanceof List<?> l && !l.isEmpty()) {
            List<Object> out = web(WEB_KIT, "SWEEP · rights back", from("./rights.mjs", "restore", l));
            done.add("rights: " + out);
            KitState.patch(KIT, Map.of("rightsBefore", List.of()));
        } else {
            done.add("no rights recorded");
        }
        // user2's admin switch, when SEED turned it off.
        Object adm = KitState.read(KIT).get("user2Admin");
        if (adm instanceof Map<?, ?> am) {
            try {
                List<Object> back = web(WEB_KIT, "SWEEP · user2 admin back on", from("./profile.mjs", "setAdminOf", am.get("who"), true));
                done.add("user2 admin: " + back);
                KitState.patch(KIT, Map.of("user2Admin", ""));
                phone("user2").refreshIdentity(project());
            } catch (AssertionError | RuntimeException e) {
                done.add("user2 admin NOT back on: " + e.getMessage());
            }
        }
        System.out.println(">>> SWEEP: " + done);
        Object contracts = KitState.read(KIT).get("contracts");
        assertTrue(!(contracts instanceof List<?> cl) || cl.isEmpty(), "Kit contracts still recorded as left: " + contracts + " · " + done);
    }
}
