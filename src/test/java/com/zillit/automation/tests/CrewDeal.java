package com.zillit.automation.tests;

import com.zillit.automation.core.DeviceUser;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.WebSteps;
import com.zillit.automation.pages.DealMemoPage;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Time Card's (and Payroll's) precondition: the week owner — whoever is logged in on user1's phone — holds an ACTIVE deal
 * that starts before the kit's weeks, so the weeks are listed and carry pay. The web Time Card kit's ensureBDeal
 * (zillit_web/e2e/timecard/deal.js), with the crew part on the phone (user, 23 Nov: kits set their own preconditions,
 * nothing blocks, users aren't static):
 * <ol>
 *   <li>the crew member's live deal on the web's All Deals (picked up at whatever stage it's at); Active → nothing to do
 *       (the deal is kept, so later runs skip all of this);</li>
 *   <li>a live deal starting after {@link #FROM} leaves the kit's earlier weeks outside it: deleted when it still can be
 *       (Draft / Issued / Awaiting Approval) and replaced, else the SEED fails saying what it holds;</li>
 *   <li>none (or a Draft): the web admin issues one from the Deal Memo kit's UK Non-Union setup, {@link #FROM} →
 *       {@link #TO};</li>
 *   <li>Issued: on the phone, the crew member completes their details, signs and sends it for approval (the Deal Memo
 *       kit's ADM-06 / ADM-10 steps);</li>
 *   <li>Awaiting Approval / Approved: every web login whose Approval Queue lists it signs, round by round, until Active.</li>
 * </ol>
 * Any step that fails fails the SEED with what was seen; the later cases still run and fail with their own evidence.
 */
final class CrewDeal {

    /** The web kit's dates (zillit_web/e2e/timecard/deal.js DEAL_FROM / DEAL_TO). */
    static final String FROM = "2026-01-05";
    static final String TO = "2027-12-31";
    private static final String MODULE = "./crew-deal.mjs";

    /** Runs web steps for the "deal-memo" kit (RoleSuiteTest.web bound to it). */
    interface Web {
        List<Object> run(String label, WebSteps.Step... steps);
    }

    private CrewDeal() {
    }

    /** Ensures the crew member on {@code crew} has an Active deal from {@link #FROM}; returns what was found and done. */
    static List<String> ensureActive(Phone crew, Web web, Function<Phone, DealMemoPage> dealMemoMenu) {
        return ensureActive(crew, web, dealMemoMenu, null);
    }

    /**
     * As above; when no web login can approve and the deal's reference is listed in {@code zillit.approveDealRefs}, the
     * department's approver on {@code approver} (a phone) approves it from Deal Memo → Approval Queue. Approving a deal is
     * a guarded action (the web kit's DM-46): only a deal the user named is approved (24 Nov, user via the parent session:
     * "Yes, approve both" for DM-022686, Nothing Phone's Time Card deal, whose only approver is user2 on the Samsung).
     */
    static List<String> ensureActive(Phone crew, Web web, Function<Phone, DealMemoPage> dealMemoMenu, Phone approver) {
        DeviceUser u = crew.who();
        Map<String, Object> who = new LinkedHashMap<>();
        who.put("name", u.name());
        who.put("designation", u.designation());
        List<String> lines = new ArrayList<>();
        Map<String, Object> row = dealOf(web, who, "find");
        lines.add(u.name() + "'s deal on All Deals: " + describe(row));
        if (row != null && !start(row).isEmpty() && start(row).compareTo(FROM) > 0) {
            String st = status(row);
            if (!st.matches("Draft|Issued|Awaiting Approval")) {
                fail(u.name() + " holds " + describe(row) + ", which starts after " + FROM + " and can't be deleted, so they can't get a "
                        + "deal that covers the kit's weeks · " + lines);
            }
            Map<String, Object> del = first(web.run("deal · delete " + row.get("ref"), WebSteps.from(MODULE, "deleteDeal", row.get("ref"))));
            lines.add("deleted " + row.get("ref") + " (starts " + start(row) + ", after " + FROM + "): " + (Boolean.TRUE.equals(del.get("gone")) ? "gone" : "STILL listed"));
            assertTrue(Boolean.TRUE.equals(del.get("gone")), row.get("ref") + " could not be deleted · " + lines);
            row = null;
        }
        if (row != null && "Active".equals(status(row))) return lines;
        // Issue (a leftover Draft is deleted first, so drafts don't pile up); an issue that ends as a Draft (24 Nov:
        // DRFT-602696 with no reference on the page) is deleted and tried once more.
        for (int attempt = 0; attempt < 2 && (row == null || "Draft".equals(status(row))); attempt++) {
            if (row != null) {
                Map<String, Object> del = first(web.run("deal · delete draft " + row.get("ref"), WebSteps.from(MODULE, "deleteDeal", row.get("ref"))));
                lines.add("deleted draft " + row.get("ref") + ": " + (Boolean.TRUE.equals(del.get("gone")) ? "gone" : "STILL listed"));
            }
            Map<String, Object> r = first(web.run("deal · issue to " + u.name(), WebSteps.from(MODULE, "issueDeal", who, FROM, TO)));
            if (r.get("refused") != null) fail("Deal Memo refused to issue " + u.name() + "'s deal: " + r.get("refused") + " · " + lines);
            lines.add("the web admin issued " + r.get("ref") + ": " + r.get("filled"));
            row = dealOf(web, who, "after issue");
            if (row != null && "Draft".equals(status(row))) lines.add("still a Draft after Issue Memo; the page read: " + r.get("page"));
        }
        if (row != null && "Issued".equals(status(row))) {
            // The crew member opens Deal Memo on the phone: Viewing first (the live-tool check runs after it).
            web.run("deal · " + u.name() + " Deal Memo Viewing", WebSteps.from(MODULE, "ensureDealMemoViewing", who));
            lines.addAll(crewCompletesSignsSends(crew, dealMemoMenu));
            row = dealOf(web, who, "after Send for Approval");
        }
        for (int round = 1; round <= 4 && row != null && status(row).matches("Awaiting Approval|Approved"); round++) {
            List<Object> r = web.run("deal · approvals round " + round,
                    new WebSteps.Step("approveEverywhere", List.of(who), true, MODULE));
            String said = String.valueOf(r.isEmpty() ? "nothing" : r.get(0));
            lines.add("approvals round " + round + ": " + said);
            row = dealOf(web, who, "after approvals round " + round);
            if (!said.contains("approved and signed")) break; // nobody connected could sign
            // A phone approver takes the next level at once: no further web round before it (parent session, 25 Nov ~01:48).
            if (approver != null) break;
        }
        if (row != null && "Awaiting Approval".equals(status(row)) && approver != null) {
            String ref = String.valueOf(row.get("ref"));
            List<String> allowed = new ArrayList<>();
            for (String a : String.valueOf(com.zillit.automation.core.Config.get("zillit.approveDealRefs")).split("[,\\s]+")) {
                if (!a.isBlank() && !"null".equals(a)) allowed.add(a.trim());
            }
            // zillit.approveOwnDeals=true: a deal THIS run just issued may be approved on the phone too (a new ref can't be
            // listed in advance; unattended runs on another day need it). Other deals still need zillit.approveDealRefs.
            boolean own = "true".equalsIgnoreCase(com.zillit.automation.core.Config.get("zillit.approveOwnDeals"));
            if (allowed.contains(ref) || own) {
                lines.add("phone approval of " + ref + " by " + approver.who().name() + ": " + approveOnPhone(approver, u, dealMemoMenu));
                for (int i = 0; i < 6 && row != null && !"Active".equals(status(row)); i++) {
                    row = dealOf(web, who, "after the phone approval");
                    if (row != null && !"Active".equals(status(row))) pause(10_000);
                }
            } else {
                lines.add(ref + " needs " + approver.who().name() + "'s approval on the phone; not approved (deal approval is guarded; "
                        + "only refs listed in zillit.approveDealRefs, or this run's own with zillit.approveOwnDeals=true, are approved)");
            }
        }
        lines.add(u.name() + "'s deal now: " + describe(row));
        assertTrue(row != null && "Active".equals(status(row)), u.name() + " has no Active deal from " + FROM
                + " (Time Card's weeks need one): " + String.join(" · ", lines));
        return lines;
    }

    /** On the phone: My Deal → the Issued deal → Complete Your Details (every empty starred field) → sign → Send for Approval. */
    private static List<String> crewCompletesSignsSends(Phone crew, Function<Phone, DealMemoPage> dealMemoMenu) {
        List<String> log = new ArrayList<>();
        DealMemoPage dm = openMyDeal(crew, dealMemoMenu);
        if (dm.completeYourDetailsShown()) {
            assertTrue(dm.openCompleteYourDetails(), "\"Complete Your Details\" should open. Screen: " + dm.describeScreen());
            List<String> filled = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                filled.addAll(dm.fillEmptyStarred(i));
                filled.addAll(dm.answerStarterChecklist()); // on whichever step shows it (Save Details needs it)
                if (i == 0) {
                    filled.addAll(dm.answerUkPaye());
                    // No "Required" markers on some builds (A001T, 23 Nov): answer the HMRC route, starter statement and the
                    // loan declarations anyway — Save Details / Send for Approval need them.
                    filled.addAll(dm.answerStarterChecklist());
                    String passport = dm.uploadPassportIfRequired(crew.udid);
                    if (passport != null && !passport.isEmpty()) fail("The required \"Passport / ID\" scan didn't upload: " + passport);
                }
                if (i < 3) assertTrue(dm.cydNext(), "\"Next\" should move on from " + DealMemoPage.CYD_STEPS.get(i) + ". Screen: " + dm.describeScreen());
            }
            if (filled.isEmpty()) {
                dm.leaveCompleteYourDetails();
            } else {
                String saved = dm.saveDetails();
                assertTrue(saved.isEmpty(), "\"Save Details\" should save and close (filled " + filled + "): " + saved);
            }
            assertTrue(dm.waitDealPage(Duration.ofSeconds(40)), "Back on the deal page after Complete Your Details. Screen: " + dm.describeScreen());
            log.add("details: filled " + filled);
        }
        String name = crew.who().name();
        boolean sent = false;
        for (int round = 0; round < 6 && !sent; round++) {
            assertTrue(dm.waitFooter(DealMemoPage.SEND, Duration.ofSeconds(40)), "Footer \"Send for Approval\" expected. Footer: " + dm.footer() + " · " + log);
            assertTrue(dm.tapFooter(DealMemoPage.SEND), "\"Send for Approval\" should be tappable");
            long deadline = System.currentTimeMillis() + 60_000;
            boolean acted = false;
            while (!acted && System.currentTimeMillis() < deadline) {
                String d = dm.dialogText(Duration.ZERO);
                if (d.contains(DealMemoPage.SEND_CONFIRM)) {
                    dm.tapDialogButton(DealMemoPage.SEND);
                    log.add("Send for Approval → " + (dm.waitSnackbar("Sent for approval", Duration.ofSeconds(30)) ? "\"Sent for approval\"" : "no snackbar"));
                    sent = true;
                    acted = true;
                } else if (d.contains(DealMemoPage.SEND_BLOCKER) || d.contains(DealMemoPage.SIGN_BLOCKER)) {
                    dm.tapDialogButton(d.contains(DealMemoPage.SIGN_BLOCKER) ? "Cancel" : "Ok");
                    fail("Send for Approval was refused on the phone: \"" + d.replace('\n', ' ') + "\" · " + log);
                } else if (dm.viewerOpen(Duration.ZERO)) {
                    String title = dm.toolbarTitle();
                    String s = dm.signInViewer(name);
                    log.add(title + ": " + s);
                    assertTrue(s.startsWith("signed"), "Signing \"" + title + "\" failed: " + s + " · " + log);
                    assertTrue(dm.waitDealPage(Duration.ofSeconds(60)), "Back on the deal page after signing. Screen: " + dm.describeScreen());
                    acted = true;
                } else {
                    String snack = dm.snackbar(Duration.ZERO);
                    if (snack.startsWith("Couldn't") || snack.contains("failed")) fail("Send for Approval: \"" + snack + "\" · " + log);
                    pause(700);
                }
            }
            assertTrue(acted, "\"Send for Approval\" opened neither the signer nor a dialog within 60 s. Screen: " + dm.describeScreen());
        }
        assertTrue(sent, "The deal wasn't sent for approval after 6 rounds: " + log);
        return log;
    }

    /** The approver, on their phone: Deal Memo → Approval Queue → Pending → the crew member's deal → Approve & Sign → signed. */
    static String approveOnPhone(Phone approver, DeviceUser crew, Function<Phone, DealMemoPage> dealMemoMenu) {
        DealMemoPage dm = dealMemoMenu.apply(approver);
        if (!dm.menuRows().contains("Approval Queue")) return "no \"Approval Queue\" in " + approver.who().name() + "'s Deal Memo menu";
        if (!dm.openMenuRow("Approval Queue", "APPROVAL QUEUE")) return "\"Approval Queue\" didn't open";
        dm.waitList(Duration.ofSeconds(30));
        dm.tapBucket("Pending");
        dm.waitList(Duration.ofSeconds(15));
        DealMemoPage.Row r = null;
        for (int i = 0; i < 6 && r == null; i++) {
            r = dm.rowOf(crew.name(), crew.designation());
            if (r == null) {
                if (i >= 2) dm.pullToRefresh();
                pause(3000);
            }
        }
        if (r == null) return crew.name() + "'s deal isn't in the Pending bucket. Screen: " + dm.describeScreen();
        if (!dm.openRow(crew.name(), crew.designation())) return "the queue row didn't open";
        if (!dm.waitFooter(DealMemoPage.APPROVE, Duration.ofSeconds(40))) {
            List<String> f = dm.footer();
            // 25 Nov 01:5x: DM-863690 waited at Level 2 on Aseries Mobiles; the web offered that level "Approve & Sign", the
            // phone's deal page (opened from Pending) had no footer at all.
            return (f == null || f.isEmpty() ? "FINDING: the deal page " + approver.who().name() + " opened from Approval Queue → Pending has no "
                    + "\"Approve & Sign\" (empty footer), while the web offers it at this level" : "no \"Approve & Sign\"") + " (footer: " + f + ")";
        }
        if (!dm.tapFooter(DealMemoPage.APPROVE)) return "\"Approve & Sign\" didn't tap";
        String how;
        String d = dm.dialogText(Duration.ofSeconds(4));
        if (d.contains("Approve this deal?")) {
            dm.tapDialogButton(DealMemoPage.APPROVE);
            how = "already signed → confirmed";
        } else {
            how = dm.signInViewer(approver.who().name());
            if (!how.startsWith("signed")) return "signing failed: " + how;
        }
        boolean snack = dm.waitSnackbar("Deal approved", Duration.ofSeconds(60));
        String last = dm.snackbar(Duration.ofSeconds(1));
        dm.toolbarBack();
        return how + " · \"Deal approved\": " + snack + (last.isEmpty() ? "" : " · last snackbar \"" + last + "\"");
    }

    private static DealMemoPage openMyDeal(Phone crew, Function<Phone, DealMemoPage> dealMemoMenu) {
        DealMemoPage dm = dealMemoMenu.apply(crew);
        assertTrue(dm.openMenuRow("My Deal", "MY DEAL"), crew.slot + ": \"My Deal\" should open \"MY DEAL\". Screen: " + dm.describeScreen());
        assertTrue(dm.waitList(Duration.ofSeconds(30)), crew.slot + ": My Deal should list the deal. Screen: " + dm.describeScreen());
        DealMemoPage.Row row = dm.firstRow();
        assertTrue(row != null, crew.slot + " (" + crew.who().name() + ") has no deal on My Deal (\"" + dm.emptyText() + "\") though the web lists it Issued");
        assertTrue(dm.openRow(null, null), "The My Deal row should open the deal page. Screen: " + dm.describeScreen());
        assertTrue(dm.dealError().isEmpty(), "The deal page failed to load: " + dm.dealError());
        return dm;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> dealOf(Web web, Map<String, Object> who, String when) {
        List<Object> r = web.run("deal · " + who.get("name") + "'s deal (" + when + ")", WebSteps.from(MODULE, "dealOf", who));
        return r.isEmpty() || !(r.get(0) instanceof Map<?, ?>) ? null : (Map<String, Object>) r.get(0);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> first(List<Object> r) {
        return r.isEmpty() || !(r.get(0) instanceof Map<?, ?>) ? Map.of() : (Map<String, Object>) r.get(0);
    }

    private static String status(Map<String, Object> row) {
        return row == null ? "" : String.valueOf(row.get("status"));
    }

    private static String start(Map<String, Object> row) {
        Object s = row == null ? null : row.get("start");
        return s == null ? "" : String.valueOf(s);
    }

    private static String describe(Map<String, Object> row) {
        return row == null ? "none" : row.get("ref") + " · " + status(row) + " · " + row.get("period");
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
