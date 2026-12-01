package com.zillit.automation.tests;

import com.zillit.automation.core.KitState;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.core.WebSteps;
import com.zillit.automation.pages.AssetRegisterPage;
import com.zillit.automation.pages.AssetRegisterPage.Card;
import com.zillit.automation.pages.AssetRegisterPage.Tile;
import com.zillit.automation.pages.CrewDoodPage;
import com.zillit.automation.pages.SettingsPage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tools → ASSET REGISTER — mirrors the iOS kit (ios-e2e/asset-register, IAR-01…06) and the web kit
 * (zillit_web/e2e/asset-register, AR-01…10) for what the Android app has; case ids AAR-nn (the Android map's plan).
 *
 * <p>Role slots (as on iOS): user1 = crew viewer (Viewing; not Accounts, not admin, no Posting): own department only,
 * no Department filter, read-only. user2 = the accountant: on Android editing needs admin or the register's Posting
 * (Accounts alone is read-only), so SEED gives user2 Viewing + Posting on the web.
 *
 * <p>Data (user, 21 Nov): SEED gives user1 Asset Register Viewing (kept, as the iOS SEED) and turns user1's Posting
 * OFF (user, 22 Nov: a true crew read-only view), and gives user2 Posting, with rights.mjs (both Postings recorded in
 * {@code ~/Downloads/zillit-e2e/android-asset-register/kit-state.json → rights}, put back by the SWEEP). The run works on the first asset user2's register lists whose name is unique: Keep and a note
 * "e2e Android note &lt;run&gt;" (AAR-04), the web accountant's Sell (AAR-05, tools/web-steps/asset-register.mjs) and
 * a PDF "e2e-android-receipt-&lt;run&gt;.pdf" (AAR-07, a copy of the web kit's test PDF pushed to the phone's
 * Documents and kept there). The SWEEP puts back the category recorded before the first change ({@code → asset}) and
 * removes the run's own PDF (Android can; never another kit's attachments). The note stays (its author and date can't
 * be put back); the asset row the first category write creates stays (no delete). Writes need
 * ZILLIT_ALLOW_DATA_CHANGES=true.
 *
 * <p>Not on Android: PO posting and PO Settings → Asset Register Rules (web SEED / AR-01 / AR-09; AAR-02 compares
 * with the web's list under the rule as it is), a wrong file type (the picker's MIME filter greys it out). Android
 * differs: "Consumption" (web "Consumables"), Accounts users without Posting are read-only, the register refreshes
 * live on another device's change (web / iOS don't), Filters and Export stay on an empty list.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AssetRegisterTest extends RoleSuiteTest {

    private static final String KIT = "android-asset-register";
    private static final Path WEB_PDF = Paths.get(System.getProperty("user.home"), "Documents", "zillit", "zillit_web", "e2e",
            "asset-register", "files", "e2e asset receipt.pdf");

    private int run;
    private Card asset;

    @Override
    protected List<Slot> slots() {
        return List.of(
                new Slot("user1", "Crew viewer: Asset Register Viewing; not Accounts, not admin, no Posting"),
                new Slot("user2", "Accountant who edits: admin or Asset Register Posting (SEED gives Posting)"));
    }

    // ------------------------------------------------------------------ helpers

    private int run() {
        if (run == 0) {
            Object n = KitState.read(KIT).get("runCounter");
            int now = n instanceof Number x ? x.intValue() : 0;
            KitState.patch(KIT, Map.of("runCounter", now + 1));
            run = now + 1;
        }
        return run;
    }

    private static void recordOnce(String key, Object value) {
        if (KitState.read(KIT).get(key) == null) {
            Map<String, Object> m = new HashMap<>();
            m.put(key, value);
            KitState.patch(KIT, m);
        }
    }

    private static void clearRecord(String key) {
        Map<String, Object> m = new HashMap<>();
        m.put(key, null);
        KitState.patch(KIT, m);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object o) {
        return o instanceof List<?> l ? (List<Object>) l : List.of();
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private AssetRegisterPage open(Phone p) {
        openTool(p, AssetRegisterPage.TOOL_NAMES);
        AssetRegisterPage ar = new AssetRegisterPage(p.driver);
        assertTrue(ar.isList(Duration.ofSeconds(45)), p.slot + ": the Asset Register should open on its list (\"ASSET REGISTER\"). Screen: "
                + ar.describeScreen());
        assertFalse(ar.hasText("Couldn't load assets", Duration.ZERO), p.slot + ": the register didn't load: " + ar.describeScreen());
        ar.resetAll();
        return ar;
    }

    /** The run's asset: this run's pick, else the one recorded, else the first card user2 lists with a unique name. */
    private Card asset(AssetRegisterPage ar) {
        if (asset != null) return asset;
        Map<String, Object> rec = map(KitState.read(KIT).get("asset"));
        if (!rec.isEmpty()) {
            asset = new Card(String.valueOf(rec.get("name")), String.valueOf(rec.get("refs")), "", "", "", "", "");
            return asset;
        }
        List<Card> all = ar.allCards();
        Map<String, Long> n = all.stream().collect(Collectors.groupingBy(c -> c.name().toUpperCase(Locale.ROOT), Collectors.counting()));
        asset = all.stream().filter(c -> n.get(c.name().toUpperCase(Locale.ROOT)) == 1).findFirst().orElse(all.isEmpty() ? null : all.get(0));
        assertTrue(asset != null, "BLOCKED (test data): user2's register lists no asset (posted PO lines matching the rule)");
        System.out.println(">>> the run's asset: " + asset);
        return asset;
    }

    private AssetRegisterPage detail(Phone p) {
        AssetRegisterPage ar = open(p);
        Card a = asset(ar);
        assertTrue(ar.openAsset(a.name(), a.refs()), p.slot + ": " + a.name() + " (" + a.refs() + ") should open its detail. Screen: "
                + ar.describeScreen());
        return ar;
    }

    /** Records the asset and its category before the run's first change (once; the SWEEP puts it back). */
    private void recordAsset(AssetRegisterPage ar) {
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("name", asset.name());
        rec.put("refs", asset.refs());
        rec.put("category", ar.category());
        recordOnce("asset", rec);
    }

    private String pkg(Phone p) {
        return p.driver.getCurrentPackage();
    }

    // ------------------------------------------------------------------ SEED

    @Test
    @Order(0)
    @DisplayName("SEED · On the web: user1 gets Asset Register Viewing (kept) with Posting OFF; user2 gets Viewing + Posting to edit on Android (both Postings recorded, put back by the SWEEP)")
    void seed() {
        requireDataChanges("gives user1 Asset Register Viewing (Posting off) and user2 Posting on the web");
        List<Object> r = web("asset-register", "SEED",
                WebSteps.step("ensureViewing", person("user1")),
                WebSteps.from("./rights.mjs", "seed", List.of(
                        Map.of("who", person("user1"), "tools", AssetRegisterPage.WEB_TOOL, "set", Map.of("Posting", false)),
                        Map.of("who", person("user2"), "tools", AssetRegisterPage.WEB_TOOL, "set", Map.of("Viewing", true, "Posting", true)))));
        Map<String, Object> u1v = map(r.get(0));
        List<Object> recs = list(r.get(1));
        assertEquals(2, recs.size(), "rights.mjs seed returns one record per user: " + recs);
        Map<String, Object> u1 = map(recs.get(0)), u2 = map(recs.get(1));
        // user1's Viewing is kept (iOS SEED): only Posting goes back — restore() skips the kinds recorded as null.
        List<Object> toRestore = new ArrayList<>();
        if (u1.get("before") != null) {
            Map<String, Object> before = new LinkedHashMap<>(map(u1.get("before")));
            before.put("Viewing", null);
            before.put("Download", null);
            Map<String, Object> rec = new LinkedHashMap<>(u1);
            rec.put("before", before);
            toRestore.add(rec);
        } else {
            toRestore.add(u1);
        }
        toRestore.add(u2);
        recordOnce("rights", toRestore);
        System.out.println(">>> user1 Viewing " + u1v + " · Posting " + u1 + " · user2 " + u2);
        assertEquals(Boolean.TRUE, map(u1v.get("after")).get("Viewing"), "user1's Asset Register Viewing");
        assertNotNull(u1.get("before"), "user1 (" + phone("user1").who().name() + ") has no grid row — a project admin; the crew viewer must not be");
        assertEquals(Boolean.FALSE, map(u1.get("after")).get("Posting"), "user1's Asset Register Posting is off: " + u1);
        if (u2.get("before") != null) assertEquals(Boolean.TRUE, map(u2.get("after")).get("Posting"), "user2's Asset Register Posting: " + u2);
        seeded = true;
    }

    // ------------------------------------------------------------------ cases

    @Test
    @Order(1)
    @DisplayName("AAR-00 · The connected users: user1 (crew viewer) and user2 (accountant who edits) are different; both have the register")
    void connectedUsers() {
        Phone c = phone("user1");
        Phone a = phone("user2");
        System.out.println(">>> crew " + c.who() + " · accountant " + a.who());
        requireRole(!c.who().admin(), "user1 (" + c.who().name() + ") is a project admin — the crew viewer must not be (an admin edits)");
        open(c);
        open(a);
    }

    @Test
    @Order(2)
    @DisplayName("AAR-01 · user2's register: \"ASSET REGISTER\", rows (refs \"… · PO-…\", \"1 × £…\", PURCHASE / RENTAL / CONSUMPTION, \"{vendor} · {dept}\"), TOTAL, Filters CATEGORY / CURRENCY / DEPARTMENT")
    void accountantRegister() {
        AssetRegisterPage ar = open(phone("user2"));
        assertEquals(AssetRegisterPage.SEARCH_HINT, ar.searchHint(), "Search hint");
        List<Card> cards = ar.visibleCards();
        System.out.println(">>> cards: " + cards);
        assertTrue(!cards.isEmpty(), "BLOCKED (test data): user2's register lists no asset — the web asset-register kit posts its POs (SEED)");
        List<String> problems = new ArrayList<>();
        for (Card c : cards) {
            if (!c.refs().contains(" · ")) problems.add(c.name() + ": refs '" + c.refs() + "'");
            if (!c.qxu().matches("[\\d.,]+ × \\D*[\\d,]+\\.\\d{2}")) problems.add(c.name() + ": qty × unit '" + c.qxu() + "'");
            if (!c.etag().isEmpty() && !Set.of("PURCHASE", "RENTAL", "CONSUMPTION").contains(c.etag().toUpperCase(Locale.ROOT))) {
                problems.add(c.name() + ": expense type '" + c.etag() + "'");
            }
            if (!c.dept().contains(" · ") && !"—".equals(c.dept())) problems.add(c.name() + ": '" + c.dept() + "'");
        }
        if (cards.stream().anyMatch(c -> "CONSUMPTION".equalsIgnoreCase(c.etag()))) {
            System.out.println(">>> wording: Android \"Consumption\" (web \"Consumables\")");
        }
        assertTrue(problems.isEmpty(), "Card fields: " + problems);
        assertTrue(ar.hasTextMatching("(?i)total", Duration.ofSeconds(2)), "The TOTAL bar");
        assertTrue(ar.totalCount().matches("\\d+ assets?"), "\"N assets\": '" + ar.totalCount() + "'");
        assertFalse(ar.totalSum().isEmpty(), "The total amount");
        assertTrue(ar.openFilters(), "Filters should open its sheet");
        List<String> texts = ar.filterTexts();
        System.out.println(">>> filters: " + texts + " · chips " + ar.categoryChips() + " · currency " + ar.currencyChips());
        assertTrue(texts.stream().anyMatch(t -> t.equalsIgnoreCase("Filters")), "Sheet title \"Filters\"");
        assertEquals(List.of("All", "Keep", "Sell"), ar.categoryChips(), "CATEGORY chips");
        assertTrue(!ar.currencyChips().isEmpty() && ar.currencyChips().stream().allMatch(c -> c.matches("[A-Z]{3} · .+")),
                "CURRENCY chips \"GBP · £\": " + ar.currencyChips());
        assertTrue(ar.departmentGroupShown(), "user2 (Posting / admin / Accounts) gets the DEPARTMENT group");
        assertTrue(texts.contains("All departments"), "\"All departments\" first in DEPARTMENT");
        assertTrue(ar.applyText().matches("Show \\d+ assets?"), "\"Show N assets\": '" + ar.applyText() + "'");
        ar.applyFilters();
        asset(ar);
        screenshot("asset-list");
    }

    @Test
    @Order(3)
    @DisplayName("AAR-09 · Search: a word of the asset's name finds it; the same word with spaces around (not trimmed) — reported")
    void searchNotTrimmed() {
        AssetRegisterPage ar = open(phone("user2"));
        Card a = asset(ar);
        String word = a.name().trim().split("\\s+")[a.name().trim().split("\\s+").length - 1].toLowerCase(Locale.ROOT);
        ar.search(word);
        boolean found = ar.visibleCards().stream().anyMatch(c -> c.name().equalsIgnoreCase(a.name()));
        ar.search(" " + word.toUpperCase(Locale.ROOT) + " ");
        boolean padded = ar.visibleCards().stream().anyMatch(c -> c.name().equalsIgnoreCase(a.name()));
        boolean empty = ar.emptyShown();
        ar.search("");
        System.out.println(">>> \"" + word + "\": " + (found ? "found" : "NOT found") + " · \" " + word.toUpperCase(Locale.ROOT) + " \": "
                + (padded ? "found" : empty ? "\"No matching assets\" (FINDING: the search isn't trimmed)" : "not found"));
        assertTrue(found, "\"" + word + "\" should find " + a.name());
    }

    @Test
    @Order(4)
    @DisplayName("AAR-02 · The lines listed follow the web's rule: user2's Android register = the web accountant's register (read only)")
    void sameAsWeb() {
        List<Object> r = web("asset-register", "the web register (read only)", WebSteps.from("./asset-register.mjs", "registerRows"));
        Map<String, Object> w = map(r.get(0));
        Set<String> web = list(w.get("names")).stream().map(o -> String.valueOf(o).trim().toUpperCase(Locale.ROOT)).collect(Collectors.toCollection(TreeSet::new));
        AssetRegisterPage ar = open(phone("user2"));
        Set<String> android = ar.allCards().stream().map(c -> c.name().trim().toUpperCase(Locale.ROOT)).collect(Collectors.toCollection(TreeSet::new));
        System.out.println(">>> web " + w.get("header") + " " + web.size() + " names · Android " + ar.totalCount() + " " + android.size() + " names");
        Set<String> onlyWeb = new TreeSet<>(web), onlyAndroid = new TreeSet<>(android);
        onlyWeb.removeAll(android);
        onlyAndroid.removeAll(web);
        assertTrue(onlyWeb.isEmpty() && onlyAndroid.isEmpty(), "Lines only on the web: " + onlyWeb + " · only on Android: " + onlyAndroid);
    }

    @Test
    @Order(5)
    @DisplayName("AAR-03 · user1 (crew): their department (Edit My Profile) only — exactly user2's lines of it, none of other departments' — no DEPARTMENT filter; the detail is read-only (no Add file, the note disabled, a Keep tap changes nothing)")
    void crewReadOnly() {
        // user2 (Accounts) lists every department's lines: user1's list is checked against them (as iOS IAR-02, 23 Nov).
        List<Card> theirs = open(phone("user2")).allCards();
        Phone c = phone("user1");
        c.goHome(project());
        SettingsPage settings = new SettingsPage(c.driver);
        String dept = settings.openSettingsTab() && settings.isLoaded(Duration.ofSeconds(15)) ? settings.department() : null;
        System.out.println(">>> user1 = " + (c.who() == null ? "?" : c.who().name() + " (" + c.who().designation() + ")") + " · department (Edit My Profile): "
                + (dept == null ? "NOT read" : dept.isBlank() ? "none set (\"Select Department\")" : dept));
        assertNotNull(dept, "user1's department: Settings → Edit My Profile didn't open or showed no department field");
        assertFalse(dept.isBlank(), "user1 has no department (Edit My Profile shows \"Select Department\"), so there is nothing to scope by");
        AssetRegisterPage ar = open(c);
        List<Card> cards = ar.allCards();
        Set<String> depts = cards.stream().map(Card::department).collect(Collectors.toCollection(TreeSet::new));
        Set<String> mine = cards.stream().map(x -> x.name().trim().toUpperCase(Locale.ROOT)).collect(Collectors.toSet());
        List<Card> own = theirs.stream().filter(x -> x.department().equalsIgnoreCase(dept)).toList();
        // A card whose row shows no department counts on neither side.
        List<Card> others = theirs.stream().filter(x -> !x.department().isBlank() && !x.department().equalsIgnoreCase(dept)).toList();
        List<String> missing = own.stream().map(Card::name).filter(n -> !mine.contains(n.trim().toUpperCase(Locale.ROOT))).toList();
        Set<String> leaked = new TreeSet<>();
        cards.stream().filter(x -> !x.department().isBlank() && !x.department().equalsIgnoreCase(dept)).forEach(x -> leaked.add(x.name() + " (" + x.department() + ")"));
        others.stream().filter(x -> mine.contains(x.name().trim().toUpperCase(Locale.ROOT))).forEach(x -> leaked.add(x.name() + " (" + x.department() + ")"));
        System.out.println(">>> user2's lines: " + theirs.size() + " · in " + dept + ": " + own.size() + " · in other departments: " + others.size()
                + " " + others.stream().map(Card::department).collect(Collectors.toCollection(TreeSet::new)));
        System.out.println(">>> user1: " + cards.size() + " assets, departments " + depts + " · " + (cards.isEmpty() ? ar.describeScreen() : ""));
        System.out.println(own.isEmpty()
                ? ">>> own-department half not checked: user2 lists no line in " + dept + " (a posted PO line raised for it would show it); only the hiding half was checked"
                : ">>> of " + dept + "'s lines user1 sees " + (own.size() - missing.size()) + " of " + own.size());
        System.out.println(">>> other departments' lines user1 sees: " + (leaked.isEmpty() ? "none" : leaked));
        assertTrue(ar.openFilters(), "Filters should open (it stays on an empty list on Android)");
        boolean deptGroup = ar.departmentGroupShown();
        ar.applyFilters();
        requireRole(!deptGroup, "user1 (" + c.who().name() + ") gets the DEPARTMENT group: Posting, admin or Accounts — the crew viewer has none");
        assertTrue(leaked.isEmpty(), "user1 sees other departments' lines: " + leaked);
        assertTrue(missing.isEmpty(), "user1 doesn't see lines of their own department (" + dept + ") that user2 lists: " + missing);
        if (cards.isEmpty()) {
            assertTrue(ar.emptyShown(), "Nothing listed: \"No matching assets\"");
            return;
        }
        Card first = cards.get(0);
        assertTrue(ar.openAsset(first.name(), first.refs()), first.name() + " should open on user1");
        boolean add = ar.addTileShown();
        boolean note = ar.noteEnabled();
        System.out.println(">>> user1 detail: Add file " + add + " · note enabled " + note);
        assertFalse(add, "No Add file for a viewer without Posting");
        assertFalse(note, "The note is disabled for a viewer without Posting");
        if (!"true".equalsIgnoreCase(com.zillit.automation.core.Config.get("zillit.allowDataChanges"))) {
            System.out.println(">>> the Keep tap is left out without ZILLIT_ALLOW_DATA_CHANGES (a category tap saves at once if the app let user1 edit)");
            return;
        }
        String before = ar.category();
        ar.tapCategory("Keep");
        String after = ar.category();
        if (!after.equals(before)) {
            ar.setCategory(before);
            fail("user1's Keep tap changed the category (" + before + " → " + after + "; put back)");
        }
    }

    @Test
    @Order(6)
    @DisplayName("AAR-04 · user2 sets Keep and a note: \"Keep\" checked; \"Last saved by <user2> · …\"; Filters → Keep lists it")
    void keepAndNote() {
        requireDataChanges("sets Keep and a note on an asset (the category is put back by the SWEEP)");
        Phone p = phone("user2");
        AssetRegisterPage ar = detail(p);
        requireRole(ar.noteEnabled() && ar.addTileShown(), p.who().name() + " can't edit on Android (needs admin or Asset Register Posting)");
        recordAsset(ar);
        if ("Keep".equals(ar.category())) {
            ar.tapCategory("Sell");
            assertEquals("Sell", ar.category(), "Already Keep: Sell first, so the case sees a change");
        }
        ar.tapCategory("Keep");
        assertEquals("Keep", ar.category(), "\"Keep\" (Retain in inventory) carries the check");
        assertEquals("Retain in inventory", ar.cardSub("catKeep"), "Keep's subtitle");
        String note = "e2e Android note " + run();
        ar.typeNote(note);
        assertTrue(ar.noteSaveEnabled(), "The note's Save turns on");
        ar.saveNote();
        String meta = ar.meta();
        System.out.println(">>> meta: " + meta + " · indicator " + ar.savedIndicator());
        assertTrue(meta.startsWith("Last saved by " + p.who().name()), "\"Last saved by " + p.who().name() + " · …\": '" + meta + "'");
        assertEquals(note, ar.noteText(), "The saved note");
        ar.toolbarBack();
        assertFalse(ar.hasText(AssetRegisterPage.UNSAVED_TITLE, Duration.ofSeconds(2)), "Nothing unsaved: no prompt");
        assertTrue(ar.isList(Duration.ofSeconds(15)), "Back on the list");
        assertTrue(ar.listedUnder("Keep", asset.name()), "Filters → Keep lists " + asset.name());
        screenshot("asset-keep");
    }

    @Test
    @Order(7)
    @DisplayName("AAR-06 · An unsaved note asks on Back: \"Unsaved note\" / \"You have unsaved changes to the note. Save before leaving?\" (Save, Discard, Cancel); Discard keeps the note and Keep")
    void unsavedNoteAsks() {
        requireDataChanges("works on the run's asset (nothing is saved here)");
        Phone p = phone("user2");
        AssetRegisterPage ar = detail(p);
        requireRole(ar.noteEnabled(), p.who().name() + " can't edit on Android");
        String saved = ar.noteText();
        String cat = ar.category();
        ar.typeNote(saved + " unsaved");
        ar.toolbarBack();
        assertTrue(ar.hasText(AssetRegisterPage.UNSAVED_TITLE, Duration.ofSeconds(5)), "Back with an unsaved note asks. Screen: " + ar.describeScreen());
        assertEquals(AssetRegisterPage.UNSAVED_MSG, ar.dialogMessage(), "The prompt's text");
        assertTrue(ar.dialogButtons().containsAll(List.of("Save", "Discard", "Cancel")), "Save / Discard / Cancel: " + ar.dialogButtons());
        assertTrue(ar.tapDialogButton("Discard"), "Discard");
        assertTrue(ar.isList(Duration.ofSeconds(15)), "Discard leaves to the list");
        assertTrue(ar.openAsset(asset.name(), asset.refs()), "The asset opens again");
        assertEquals(saved, ar.noteText(), "The note as saved before");
        assertEquals(cat, ar.category(), "The category is untouched (it is never part of the prompt)");
    }

    @Test
    @Order(8)
    @DisplayName("AAR-05 · The web accountant sets Sell: user2's open detail turns to Sell within 15 s without leaving it (Android follows asset_updated)")
    void webChangeLive() {
        requireDataChanges("the web accountant sets Sell on the run's asset (put back by the SWEEP)");
        Phone p = phone("user2");
        AssetRegisterPage ar = detail(p);
        recordAsset(ar);
        String before = ar.category();
        if ("Sell".equals(before)) {
            ar.tapCategory("Keep");
            before = ar.category();
        }
        List<Object> r = web("asset-register", "AAR-05: the accountant sets Sell",
                WebSteps.from("./asset-register.mjs", "setCategory", asset.name(), "Sell"));
        System.out.println(">>> web: " + r.get(0));
        String now = before;
        long t0 = System.currentTimeMillis();
        while (!"Sell".equals(now) && System.currentTimeMillis() - t0 < 15_000) {
            sleep(1000);
            now = ar.category();
        }
        System.out.println(">>> user2's open detail after " + (System.currentTimeMillis() - t0) + " ms: " + now);
        assertEquals("Sell", now, "user2's open detail didn't follow the web's Sell within 15 s (was " + before + ")");
    }

    @Test
    @Order(9)
    @DisplayName("AAR-07 · user2 adds a PDF: Add file → \"Document\" → \"e2e-android-receipt-<run>.pdf\": \"Pending upload\", \"· 1 pending\"; header Save → one more file, kind \"PDF\"")
    void addPdf() throws IOException {
        requireDataChanges("adds a PDF to the run's asset (the SWEEP removes it)");
        Phone p = phone("user2");
        assertTrue(Files.exists(WEB_PDF), "The web kit's test PDF is missing: " + WEB_PDF);
        String file = "e2e-android-receipt-" + run() + ".pdf";
        Path copy = Files.createDirectories(Paths.get("build", "fixtures")).resolve(file);
        Files.copy(WEB_PDF, copy, StandardCopyOption.REPLACE_EXISTING);
        CrewDoodPage.adb(p.udid, "push", copy.toAbsolutePath().toString(), "/sdcard/Documents/" + file);
        CrewDoodPage.adb(p.udid, "shell", "am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d 'file:///sdcard/Documents/"
                + file + "'");
        AssetRegisterPage ar = detail(p);
        requireRole(ar.addTileShown(), p.who().name() + " has no Add file (needs admin or Asset Register Posting)");
        int before = AssetRegisterPage.files(ar.attachmentCount());
        String app = pkg(p);
        assertTrue(ar.addDocument(file, app), "Add file → Document → " + file + " in the system picker. Screen: " + ar.describeScreen());
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("name", file);
        rec.put("asset", asset.name());
        KitState.patch(KIT, Map.of("attachment", rec));
        String pending = ar.attachmentCount();
        List<Tile> staged = ar.tiles();
        System.out.println(">>> staged: " + pending + " · " + staged);
        assertTrue(pending.endsWith("· 1 pending"), "\"N files · 1 pending\": '" + pending + "'");
        assertTrue(staged.stream().anyMatch(t -> t.name().equals(file) && AssetRegisterPage.PENDING.equals(t.size())), "The tile reads \"Pending upload\"");
        assertTrue(ar.headerSaveShown(), "The header Save shows while a file is staged");
        ar.headerSave();
        String after = ar.attachmentCount();
        Tile mine = ar.tiles().stream().filter(t -> t.name().equals(file)).findFirst().orElse(null);
        System.out.println(">>> saved: " + after + " · " + mine);
        assertEquals(before + 1, AssetRegisterPage.files(after), "One more file: '" + after + "'");
        assertFalse(after.contains("pending"), "Nothing pending after Save: '" + after + "'");
        assertNotNull(mine, file + " is on the asset");
        assertEquals("PDF", mine.kind().toUpperCase(Locale.ROOT), "The tile's kind");
        assertFalse(AssetRegisterPage.PENDING.equals(mine.size()), "Uploaded, not pending");
        screenshot("asset-pdf");
    }

    @Test
    @Order(10)
    @DisplayName("AAR-08 · Export (user2): \"Export\" → \"PDF\" / \"Excel (XLSX)\" → asset-register.pdf / .xlsx in the app cache (opened outside the app); user1 without the right: no dialog")
    void export() {
        Phone p = phone("user2");
        AssetRegisterPage ar = open(p);
        String app = pkg(p);
        Map<String, Boolean> made = new LinkedHashMap<>();
        for (String[] f : new String[][]{{"PDF", "asset-register.pdf"}, {"Excel (XLSX)", "asset-register.xlsx"}}) {
            Map<String, Long> before = CrewDoodPage.cacheFiles(p.udid, app);
            assertTrue(ar.openExport(), "Export should open its dialog for user2 (admin or the download right). Screen: " + ar.describeScreen());
            assertEquals("Export", ar.dialogTitle(), "Dialog title");
            assertTrue(ar.exportItems().containsAll(List.of("PDF", "Excel (XLSX)")), "Items: " + ar.exportItems());
            assertTrue(ar.pickExport(f[0]), "Pick " + f[0]);
            long t0 = System.currentTimeMillis();
            boolean fresh = false;
            while (!fresh && System.currentTimeMillis() - t0 < 60_000) {
                sleep(1500);
                Map<String, Long> now = CrewDoodPage.cacheFiles(p.udid, app);
                fresh = now.containsKey(f[1]) && (!before.containsKey(f[1]) || now.get(f[1]) > before.get(f[1]));
            }
            new CrewDoodPage(p.driver).returnToApp(app);
            made.put(f[1], fresh);
        }
        System.out.println(">>> exports: " + made);
        assertTrue(made.values().stream().allMatch(Boolean::booleanValue), "Export files in /sdcard/Android/data/" + app + "/cache: " + made);

        Phone c = phone("user1");
        AssetRegisterPage cr = open(c);
        boolean dialog = cr.openExport();
        if (dialog) cr.back();
        System.out.println(">>> user1 Export: " + (dialog ? "the dialog opens (user1 has the download right — Viewing drags Download along on the web)"
                : "no dialog (\"You don't have export access\")"));
    }

    // ------------------------------------------------------------------ SWEEP

    @Test
    @Order(99)
    @DisplayName("SWEEP · user2 removes the run's PDF and puts back the category recorded before the first change; the web puts user1's and user2's Posting back")
    void sweep() {
        requireDataChanges("removes the run's PDF, puts the category back, and the rights on the web");
        Map<String, Object> rec = map(KitState.read(KIT).get("asset"));
        Map<String, Object> att = map(KitState.read(KIT).get("attachment"));
        if (!rec.isEmpty() || !att.isEmpty()) {
            Phone p = phone("user2");
            AssetRegisterPage ar = open(p);
            String name = String.valueOf(!rec.isEmpty() ? rec.get("name") : att.get("asset"));
            String refs = rec.isEmpty() ? "" : String.valueOf(rec.get("refs"));
            assertTrue(ar.openAsset(name, refs), "The run's asset " + name + " should open");
            if (!att.isEmpty()) {
                String file = String.valueOf(att.get("name"));
                if (ar.tiles().stream().anyMatch(t -> t.name().equals(file))) {
                    int before = AssetRegisterPage.files(ar.attachmentCount());
                    assertTrue(ar.removeTile(file), "Remove " + file);
                    ar.headerSave();
                    assertFalse(ar.tiles().stream().anyMatch(t -> t.name().equals(file)), file + " is gone");
                    assertEquals(before - 1, AssetRegisterPage.files(ar.attachmentCount()), "One file fewer");
                }
                clearRecord("attachment");
            }
            if (!rec.isEmpty()) {
                String want = String.valueOf(rec.get("category"));
                assertTrue(ar.setCategory("null".equals(want) ? "" : want), "The category back to '" + want + "'");
                clearRecord("asset");
            }
            ar.toolbarBack();
            if (ar.hasText(AssetRegisterPage.UNSAVED_TITLE, Duration.ofSeconds(2))) ar.tapDialogButton("Discard");
        }
        Object rights = KitState.read(KIT).get("rights");
        if (rights == null) {
            System.out.println(">>> SWEEP: no rights recorded to put back");
            return;
        }
        web("asset-register", "SWEEP", WebSteps.from("./rights.mjs", "restore", rights));
        clearRecord("rights");
    }
}
