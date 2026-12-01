package com.zillit.automation.tests;

import com.zillit.automation.core.Phone;
import com.zillit.automation.core.KitState;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.core.WebSteps;
import com.zillit.automation.pages.AdDashboardPage;
import com.zillit.automation.pages.SaPortalPage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tools → SUPPORTING ARTISTES / EXTRAS ("Extras Portal") — mirrors the web kit
 * (zillit_web/e2e/supporting-artists, SA-02…21) and the iOS kit (ISA-01…21).
 *
 * <p>Role slots (as on iOS): user1 = the supporting artiste — on the AD Register
 * and booked on a submitted day (the web AD Dashboard kit's artiste C; run that kit
 * first: it submits today's day, which makes the voucher); user2 = the AD, who
 * answers the query from AD Dashboard → Artiste Queries.
 *
 * <p>Data (web kit decisions, 21 Nov): the voucher is signed ONCE per submitted
 * day with a typed signature and both consents (Android has no signature library);
 * a later run finds it signed and checks it read-only. One query thread per day:
 * "e2e query android &lt;date&gt;" is raised once, a later run that day adds to it;
 * user2 replies, user1 resolves (queries can't be deleted). The profile's mobile
 * number is changed, saved, checked and put back. Writes need
 * ZILLIT_ALLOW_DATA_CHANGES=true.
 *
 * <p>Not on Android: "Export all" (SA-06 / ISA-05), the KPI row (SA-02), and the
 * "Raise a query about this voucher" link; the New query dialog has no topic or
 * priority.
 *
 * <p>22 Nov (the user's setup spec, matched to web SA-22 without asking): ASA-22 —
 * Productions shows only the current project (ProductionsFragment.kt:125,168: one card per
 * production, titled with the project name); ASA-23 — Pay History lists the past
 * vouchers, signed and not signed (user's rule). Android's Pay History lists pay runs
 * ("N day(s) · Week …", PayFragment.kt:145), never voucher codes, so ASA-23 is expected
 * to fail and says what it saw. No case skips (user: "never skip"): a missing voucher or
 * query fails with what the phone showed; today's query already resolved by an earlier
 * run is checked as it is (one thread per day; the AD's composer is gone once resolved,
 * AdQueryDetailActivity.kt:175).
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SupportingArtistesTest extends RoleSuiteTest {

    private String voucherCode = "";

    @Override
    protected List<Slot> slots() {
        return List.of(
                new Slot("user1", "Supporting artiste: on the AD Register, booked on a submitted day"),
                new Slot("user2", "AD: answers user1's query (AD Dashboard → Artiste Queries)"));
    }

    @Test
    @Order(0)
    @DisplayName("SEED · On the web: user1 gets Supporting Artistes Viewing (kept); user2 gets AD Dashboard Posting (recorded; the SWEEP puts it back); user1 on the AD Register (moved to Stand-Ins when the crew picker needs it; put back by the SWEEP) and on today's submitted day")
    void seed() {
        requireDataChanges("sets the Supporting Artistes / AD Dashboard rights on the web");
        List<Object> r = web("supporting-artists", "SEED",
                WebSteps.step("ensureViewing", person("user1")),
                WebSteps.from("./rights.mjs", "seed", List.of(Map.of("who", person("user2"),
                        "tools", AdDashboardTest.AD_TOOL, "set", Map.of("Viewing", true, "Posting", true)))));
        AdDashboardTest.recordOnce("android-supporting-artists", "adRights", r.get(1));
        seeded = true;
        // user1 on the AD Register and on a submitted day, so the Extras Portal has their voucher. Users aren't static
        // (24 Nov: user1 is a new login, a Camera crew member, "Not added as an artiste"), so the kit does it itself with
        // the web AD kit's steps (tools/web-steps/sa-artiste.mjs): registered as a crew artiste (moved to Stand-Ins first
        // when the AD's crew picker doesn't offer them; recorded, and the SWEEP puts it back), booked on today, called in,
        // wrapped and the day submitted.
        List<Object> a = web("supporting-artists", "user1 on the AD Register and today's submitted day",
                WebSteps.from("./sa-artiste.mjs", "ensureArtiste", person("user1")),
                WebSteps.from("./sa-artiste.mjs", "ensureVoucherDay", person("user1")));
        Map<String, Object> art = asMap(a.get(0));
        Map<String, Object> day = asMap(a.size() > 1 ? a.get(1) : null);
        if (art.get("moved") != null) {
            AdDashboardTest.recordOnce("android-supporting-artists", "user1Profile", Map.of("who", person("user1"), "was", art.get("moved")));
        }
        artisteSetup = "Register: " + art.get("said") + " · day: " + day.get("said");
        System.out.println(">>> " + artisteSetup);
        assertTrue(Boolean.TRUE.equals(art.get("registered")), "user1 should be on the AD Register: " + art.get("said"));
        assertTrue(Boolean.TRUE.equals(day.get("ok")), "user1 should be on a submitted day (their voucher): " + day.get("said"));
    }

    /** What SEED did for user1 on the AD Register and the day (for the cases' failure messages). */
    private static String artisteSetup = "SEED didn't run";

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    private SaPortalPage portal() {
        Phone p = phone("user1");
        openTool(p, SaPortalPage.TOOL_NAMES);
        SaPortalPage sa = new SaPortalPage(p.driver);
        requireRole(!sa.notAnArtiste(), p.who().name() + " isn't on the AD Register (\"Not added as an artiste\"); SEED: " + artisteSetup);
        assertTrue(sa.isDashboard(Duration.ofSeconds(30)), "The Extras Portal dashboard should load. Screen: " + sa.describeScreen());
        return sa;
    }

    private SaPortalPage vouchers() {
        SaPortalPage sa = portal();
        assertTrue(sa.openDashRow("rowVouchers", "VOUCHERS"), "My Vouchers should open");
        sa.waitLoaded(Duration.ofSeconds(30), "rows", "rvTitle", "emptyView");
        return sa;
    }

    private static String today() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    /** One query thread per day (web kit decision, 21 Nov). */
    private static String queryTitle() {
        return "e2e query android " + today();
    }

    @Test
    @Order(1)
    @DisplayName("ASA-01 · Dashboard (user1): \"Welcome back, <user1>\", WORK and MY ACCOUNT rows; \"Action needed\" while a voucher waits")
    void dashboard() {
        SaPortalPage sa = portal();
        String welcome = sa.welcome();
        String first = phone("user1").who().name().split("\\s+")[0];
        System.out.println(">>> " + welcome + " | hero=" + sa.heroShown() + " '" + sa.heroTitle() + "'");
        assertTrue(welcome.startsWith("Welcome back") && welcome.contains(first),
                "The dashboard should greet " + first + ": '" + welcome + "'");
        assertEquals("My Vouchers", sa.dashRow("rowVouchers")[0]);
        assertEquals("Productions", sa.dashRow("rowProductions")[0]);
        assertEquals("Pay History", sa.dashRow("rowPay")[0]);
        assertEquals("Queries", sa.dashRow("rowQueries")[0]);
        assertEquals("Profile", sa.dashRow("rowProfile")[0]);
        String vouchersSub = sa.dashRow("rowVouchers")[1];
        boolean awaiting = vouchersSub.contains("awaiting signature");
        assertEquals(awaiting, sa.heroShown(), "\"Action needed — voucher awaiting signature\" shows exactly while a voucher waits ("
                + vouchersSub + ")");
        if (sa.heroShown()) assertEquals("Action needed — voucher awaiting signature", sa.heroTitle());
        screenshot("sa-dashboard");
    }

    @Test
    @Order(2)
    @DisplayName("ASA-02 · My Vouchers (user1): All / To sign / Signed / Paid with counts; the newest voucher is listed (Sign now until signed)")
    void myVouchers() {
        SaPortalPage sa = vouchers();
        List<String> chips = sa.chips();
        System.out.println(">>> chips " + chips + " statuses " + sa.voucherStatuses());
        assertTrue(chips.get(0).startsWith("All") && chips.get(1).startsWith("To sign")
                && chips.get(2).startsWith("Signed") && chips.get(3).startsWith("Paid"), "Chips All / To sign / Signed / Paid: " + chips);
        assertFalse(sa.voucherTitles().isEmpty(), "user1 has no vouchers — the web AD Dashboard kit books and submits their day: run it "
                + "first. Screen: " + sa.describeScreen());
        assertTrue(sa.voucherStatuses().stream().allMatch(s -> List.of("Paid", "Signed", "Sign now", "Pending").contains(s)),
                "Voucher statuses Paid / Signed / Sign now / Pending: " + sa.voucherStatuses());
        assertFalse(sa.hasText("Export all", Duration.ofSeconds(1)), "Android has no \"Export all\" (web SA-06 / iOS ISA-05)");
    }

    @Test
    @Order(3)
    @DisplayName("ASA-03 · The newest voucher's page (user1): CALL / WRAP / MEAL / CATEGORY, Pay breakdown, Gross Total; Export PDF opens the chooser")
    void voucherPage() {
        SaPortalPage sa = vouchers();
        assertTrue(sa.openVoucher(""), "user1 should have a voucher to open (the web AD Dashboard kit submits their day). Screen: "
                + sa.describeScreen());
        voucherCode = sa.textOf("hCode");
        String date = sa.textOf("hTitle");
        String kitDay = DateTimeFormatter.ofPattern("EEE dd MMM yyyy", Locale.UK).format(LocalDate.now(ZoneOffset.UTC));
        System.out.println(">>> voucher " + voucherCode + " · " + date + " (today " + kitDay + ") gross=" + sa.textOf("dGross"));
        for (String id : new String[]{"cCall", "cWrap", "cMeal", "cCategory"}) {
            assertTrue(sa.shown(id, Duration.ofSeconds(3)), "Voucher field " + id);
        }
        assertTrue(sa.scrollToText("Day rate"), "The pay breakdown starts with \"Day rate\"");
        assertFalse(sa.textOf("dGross").isEmpty(), "Gross Total expected");
        assertTrue(sa.exportPdfOpensChooser(), "Export PDF should hand the PDF to the system chooser");
        screenshot("sa-voucher");
    }

    @Test
    @Order(4)
    @DisplayName("ASA-04 · Sign the waiting voucher (user1): Sign stays off until a typed name and both consents; → \"Voucher signed\", Signed by user1 (or, if already signed, the signature read-only)")
    void signVoucher() {
        SaPortalPage sa = vouchers();
        boolean waiting = sa.textOf("chipPending").matches("To sign [1-9]\\d*");
        assertTrue(waiting ? sa.openActionNeeded() : (sa.openVoucher(voucherCode) || sa.openVoucher("")),
                "A voucher should open (" + (waiting ? "ACTION NEEDED → Review & Sign" : "the newest") + "). Screen: " + sa.describeScreen());
        String me = phone("user1").who().name();
        if (sa.signButtonShown()) {
            requireDataChanges("signs the submitted day's voucher (can't be undone)");
            assertTrue(sa.openSignDialog(), "\"Sign\" should open \"Sign voucher\"");
            assertFalse(sa.dialogSignReady(), "Sign must be off with nothing filled");
            sa.typeSignature(me);
            assertFalse(sa.dialogSignReady(), "Sign must stay off without the consents");
            sa.tick("consentAccuracy");
            assertFalse(sa.dialogSignReady(), "Sign must stay off with one consent");
            sa.tick("consentEsign");
            assertTrue(sa.dialogSignReady(), "Typed name + both consents enable Sign");
            assertTrue(sa.tapDialogSign(), "Sign should submit");
            sa.waitLoaded(Duration.ofSeconds(30), "signCard");
        } else {
            System.out.println(">>> voucher " + voucherCode + " has no Sign (signed already or day not submitted) — read-only check");
        }
        assertTrue(sa.signedCardShown(), "The voucher should show its signature. Screen: " + sa.describeScreen());
        assertTrue(sa.hasTextContaining("Signed by", Duration.ofSeconds(3)), "\"✓  Signed by …\" expected");
        assertFalse(sa.signButtonShown(), "No second signature");
        screenshot("sa-signed");
    }

    @Test
    @Order(10)
    @DisplayName("ASA-10 · user1 raises today's query on the voucher (or adds to today's thread): listed Active")
    void raiseQuery() {
        requireDataChanges("raises a query (queries can't be deleted)");
        SaPortalPage sa = portal();
        assertTrue(sa.openDashRow("rowQueries", "QUERIES"), "Queries should open");
        sa.waitLoaded(Duration.ofSeconds(20), "qrTitle", "emptyView");
        String queryTitle = queryTitle();
        if (sa.queryTitles().contains(queryTitle)) {
            assertTrue(sa.openQueryThread(queryTitle), "Today's thread should open");
            if (sa.hasText("Resolved", Duration.ofSeconds(2)) && !sa.hasText("Active", Duration.ofSeconds(1))) {
                System.out.println(">>> today's query is already resolved — one thread per day; ASA-11 / ASA-12 check it as it is");
                return;
            }
            assertTrue(sa.sendReply("e2e follow-up " + System.currentTimeMillis() % 100000), "Adding to today's thread should post");
            // The Active count is on the list, not in the thread (24 Nov r9: segActive read "" from inside the thread).
            sa.toolbarBack();
            if (!sa.waitLoaded(Duration.ofSeconds(10), "qrTitle")) {
                sa.toolbarBack(); // the first Back may only have closed the keyboard
                sa.waitLoaded(Duration.ofSeconds(15), "qrTitle");
            }
        } else {
            assertTrue(sa.raiseQuery(voucherCode, queryTitle, "Missing allowance on " + today() + " (Android e2e)"),
                    "New → Raise should be reachable");
            sa.waitLoaded(Duration.ofSeconds(20), "qrTitle");
            assertTrue(sa.queryTitles().contains(queryTitle), "The query should be listed: " + sa.queryTitles());
        }
        assertTrue(sa.textOf("segActive").matches("Active [1-9]\\d*"), "It counts as Active: " + sa.textOf("segActive"));
    }

    @Test
    @Order(11)
    @DisplayName("ASA-11 · user2 answers it as the AD: AD Dashboard → Artiste Queries → the query → \"Send reply\" (resolved earlier today: checked as it is)")
    void adReplies() {
        requireDataChanges("replies to the query as the AD");
        String queryTitle = queryTitle();
        Phone p = phone("user2");
        openTool(p, AdDashboardPage.TOOL_NAMES);
        AdDashboardPage ad = new AdDashboardPage(p.driver);
        assertTrue(ad.isHome(Duration.ofSeconds(20)) && ad.openSection("Artistes")
                && ad.openRow("Artiste Queries", "QUERIES"), "AD Dashboard → Artiste Queries should open");
        assertTrue(ad.openQuery(queryTitle), "user2 should find \"" + queryTitle + "\" (ASA-10 raises it). Screen: " + ad.describeScreen());
        if (ad.composerShown()) {
            // 24 Nov build: the composer reads "Reply…" (older builds "Reply to <artiste>…").
            assertTrue(ad.textOf("replyInput").startsWith("Reply"), "The composer reads \"Reply…\": " + ad.textOf("replyInput"));
            assertTrue(ad.sendReply("e2e AD reply " + System.currentTimeMillis() % 100000), "\"Send reply\" should post the reply");
        } else {
            System.out.println(">>> \"" + queryTitle + "\" has no composer: resolved by an earlier run today — checked as it is");
            assertTrue(ad.hasText("Resolved", Duration.ofSeconds(3)), "No composer, so the query should read Resolved. Screen: " + ad.describeScreen());
            assertTrue(ad.hasTextContaining("e2e AD reply", Duration.ofSeconds(3)) || ad.scrollToTextMatching("e2e AD reply.*"),
                    "The AD's earlier reply should be in the resolved thread. Screen: " + ad.describeScreen());
        }
    }

    @Test
    @Order(12)
    @DisplayName("ASA-12 · user1 reads the AD's reply and resolves the query; it moves to Resolved")
    void artisteResolves() {
        requireDataChanges("resolves the query");
        String queryTitle = queryTitle();
        SaPortalPage sa = portal();
        assertTrue(sa.openDashRow("rowQueries", "QUERIES"), "Queries should open");
        assertTrue(sa.openQueryThread(queryTitle), "\"" + queryTitle + "\" should open (ASA-10). Queries: " + sa.queryTitles());
        assertTrue(sa.hasTextContaining("e2e AD reply", Duration.ofSeconds(8)) || sa.scrollToTextMatching("e2e AD reply.*"),
                "user1 should read the AD's reply (ASA-11). Screen: " + sa.describeScreen());
        sa.scrollToTop();
        if ("Reopen".equalsIgnoreCase(sa.textOf("resolveBtn"))) {
            System.out.println(">>> already resolved (an earlier run today): \"Reopen\" shows — checked as it is");
        } else {
            assertTrue(sa.resolve(), "\"Resolve\" should mark it resolved (the artiste can resolve on Android). Screen: " + sa.describeScreen());
        }
        sa.toolbarBack();
        sa.tapId("segResolved");
        assertTrue(sa.queryTitles().contains(queryTitle), "Resolved should list it: " + sa.queryTitles());
    }

    @Test
    @Order(20)
    @DisplayName("ASA-20 · Profile (user1): Edit details → mobile number changed → saved and shown; then put back")
    void profilePhone() {
        requireDataChanges("changes the profile's mobile number and puts it back");
        SaPortalPage sa = portal();
        assertTrue(sa.openDashRow("rowProfile", "PROFILE"), "Profile should open");
        assertTrue(sa.tapId("editBtn") && sa.waitToolbarTitle("EDIT DETAILS", Duration.ofSeconds(15)), "Edit details should open");
        String was = sa.fieldValue("Mobile number");
        // Web SA-20: an empty phone is set to a test number and left there (nothing to put back).
        boolean hadNumber = was.matches(".*\\d{4,}.*");
        String digits = hadNumber ? was.replaceAll("\\D", "") : "";
        String changed;
        if (hadNumber) {
            char last = digits.charAt(digits.length() - 1);
            changed = digits.substring(0, digits.length() - 1) + (char) ('0' + (last - '0' + 1) % 10);
        } else {
            changed = "7700" + String.format("%06d", System.currentTimeMillis() % 1000000);
            System.out.println(">>> the profile has no mobile number ('" + was + "'): set to " + changed + " and left (nothing to put back)");
        }
        assertTrue(sa.setField("Mobile number", changed), "The mobile number field should take text");
        // A new artiste's record lacks the other required details (address, nationality, tax): filled as the web kit's SA-20.
        System.out.println(">>> required profile fields filled: " + sa.fillRequiredProfile(phone("user1").who().name()));
        boolean saved = sa.saveProfile();
        if (!saved) {
            // The form names its first missing field in a toast; fill again (a pick can reveal a field) and save once more.
            System.out.println(">>> first Save stayed: toast \"" + sa.lastSaveToast + "\"; filled again: " + sa.fillRequiredProfile(phone("user1").who().name()));
            saved = sa.saveProfile();
        }
        assertTrue(saved, "Save changes should return to Profile (\"Your details have been updated\"); the form said \""
                + sa.lastSaveToast + "\". Screen: " + sa.describeScreen());
        String tail = changed.substring(changed.length() - 4);
        boolean shown = sa.scrollToTextMatching(".*" + String.join("\\s?", tail.split("")) + ".*");
        System.out.println(">>> phone " + was + " → " + changed + " shown on Profile=" + shown);
        // put it back whatever happened above
        sa.scrollToTop();
        if (hadNumber && sa.tapId("editBtn") && sa.waitToolbarTitle("EDIT DETAILS", Duration.ofSeconds(15))) {
            sa.setField("Mobile number", digits);
            assertTrue(sa.saveProfile(), "Putting the number back should save");
        }
        assertTrue(shown, "Profile should show the new number " + changed);
    }

    @Test
    @Order(21)
    @DisplayName("ASA-21 · Productions and Pay History (user1) render (cards, or \"No productions yet\" / \"No pay runs yet.\")")
    void productionsAndPay() {
        SaPortalPage sa = portal();
        assertTrue(sa.openDashRow("rowProductions", "PRODUCTIONS"), "Productions should open");
        assertTrue(sa.hasAnyText(Duration.ofSeconds(15), "View vouchers", "No productions yet"),
                "Productions shows its card or the empty text. Screen: " + sa.describeScreen());
        sa.toolbarBack();
        assertTrue(sa.openDashRow("rowPay", "PAY"), "Pay History should open");
        assertTrue(sa.hasText("Pay History", Duration.ofSeconds(10)), "The Pay History heading");
        assertTrue(sa.hasAnyText(Duration.ofSeconds(10), "No pay runs yet.") || !sa.texts("prTitle").isEmpty(),
                "Pay runs or \"No pay runs yet.\"");
    }

    @Test
    @Order(22)
    @DisplayName("ASA-22 · Productions (user1) shows only this project: one card, titled with the current project (or \"Current Production\"), \"Active\" (web SA-22)")
    void productionsOnlyThisProject() {
        SaPortalPage sa = portal();
        assertTrue(sa.openDashRow("rowProductions", "PRODUCTIONS"), "Productions should open");
        assertTrue(sa.hasAnyText(Duration.ofSeconds(15), "View vouchers", "No productions yet"),
                "Productions shows its cards or the empty text. Screen: " + sa.describeScreen());
        List<String> titles = sa.productionTitles();
        int cards = sa.productionCardCount();
        String footer = sa.firstTextMatching("Gross: .*Shoot days: \\d+");
        System.out.println(">>> productions " + titles + " · cards on screen " + cards + " · " + footer + " (project " + project() + ")");
        screenshot("sa-productions-only");
        assertFalse(sa.hasText("No productions yet", Duration.ofSeconds(1)),
                "user1 is booked on a submitted day, so Productions should show this project's card. Screen: " + sa.describeScreen());
        assertEquals(1, titles.size(), "Only the current project's card expected (user, 22 Nov), found " + titles);
        assertTrue(cards <= 1, "One production card (one \"View vouchers\") expected, saw " + cards);
        assertTrue(titles.get(0).equals(project()) || titles.get(0).equals("Current Production"),
                "The card should be titled \"" + project() + "\" (or \"Current Production\"): " + titles);
    }

    @Test
    @Order(23)
    @DisplayName("ASA-23 · Pay History (user1) lists the past vouchers, signed and not signed (user, 22 Nov; web SA-22) — Android lists pay runs, so a voucher missing there is reported")
    void payHistoryListsVouchers() {
        SaPortalPage sa = vouchers();
        List<String> codes = sa.textsScrolled("rvTitle", 6);
        List<String> statuses = sa.textsScrolled("rvStatus", 6);
        assertFalse(codes.isEmpty(), "No voucher in My Vouchers to look for (the web AD Dashboard kit submits a day for user1). Screen: "
                + sa.describeScreen());
        sa.toolbarBack();
        assertTrue(sa.isDashboard(Duration.ofSeconds(15)), "Back on the Extras Portal dashboard");
        assertTrue(sa.openDashRow("rowPay", "PAY"), "Pay History should open");
        assertTrue(sa.hasText("Pay History", Duration.ofSeconds(10)), "The Pay History heading");
        List<String> pay = sa.screenTextsScrolled(8);
        sa.scrollToTop();
        List<String> runs = sa.textsScrolled("prTitle", 6);
        List<String> missing = codes.stream().filter(c -> pay.stream().noneMatch(t -> t.contains(c))).toList();
        System.out.println(">>> My Vouchers " + codes + " " + statuses + " · Pay History runs " + runs + " · missing " + missing);
        screenshot("sa-pay-history-vouchers");
        assertTrue(missing.isEmpty(), "Pay History doesn't list the past vouchers, signed and not signed (user, 22 Nov): " + missing.size()
                + " of " + codes.size() + " missing " + missing + ". Android's Pay History lists pay runs (\"N day(s) · Week …\", "
                + "PayFragment.kt:145), not vouchers. Pay runs: " + runs + (runs.isEmpty() ? " (\"No pay runs yet.\")" : ""));
    }

    @Test
    @Order(99)
    @DisplayName("SWEEP · On the web: user2's AD Dashboard Posting and user1's department / designation put back as SEED found them")
    void sweep() {
        requireDataChanges("puts user2's AD Dashboard rights and user1's department back on the web");
        Object rec = KitState.read("android-supporting-artists").get("adRights");
        if (rec == null) {
            System.out.println(">>> SWEEP: no AD rights recorded to put back");
        } else {
            web("supporting-artists", "SWEEP", WebSteps.from("./rights.mjs", "restore", rec));
            AdDashboardTest.clearRecord("android-supporting-artists", "adRights");
        }
        // user1's department / designation, when SEED moved them to Stand-Ins for the AD's crew picker.
        Map<String, Object> prof = asMap(KitState.read("android-supporting-artists").get("user1Profile"));
        if (!prof.isEmpty()) {
            List<Object> r = web("supporting-artists", "SWEEP · user1's department back",
                    WebSteps.from("./sa-artiste.mjs", "restoreProfile", prof.get("who"), prof.get("was")));
            System.out.println(">>> SWEEP: " + r);
            AdDashboardTest.clearRecord("android-supporting-artists", "user1Profile");
        }
    }
}
