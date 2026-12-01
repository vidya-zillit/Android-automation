package com.zillit.automation.tests;

import com.zillit.automation.core.Config;
import com.zillit.automation.core.KitState;
import com.zillit.automation.core.Phone;
import com.zillit.automation.core.RoleSuiteTest;
import com.zillit.automation.core.WebSteps;
import com.zillit.automation.pages.ExpenseCardsPage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.opentest4j.TestAbortedException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.zillit.automation.core.WebSteps.step;
import static com.zillit.automation.pages.ExpenseCardsPage.CARD;
import static com.zillit.automation.pages.ExpenseCardsPage.CODING;
import static com.zillit.automation.pages.ExpenseCardsPage.EXTENSION;
import static com.zillit.automation.pages.ExpenseCardsPage.QUEUE;
import static com.zillit.automation.pages.ExpenseCardsPage.TRANSACTIONS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tools → PRODUCTION EXPENSE CARDS — matches the iOS kit (ios-e2e/card-expenses, ICE-01…22) and the web kit
 * (zillit_web/e2e/card-expenses, CE-…) scenario by scenario where Android has the screen. Case plan:
 * android-map-expense-cards.md § 6c, then the user's full spec (22 Nov: "complete all").
 *
 * <p>Role slots (whoever is logged in on each device is that slot's user; phones play crew roles only):
 * <ul>
 *   <li>user1 — crew card holder: requests cards, uploads and deletes receipts, asks for top-ups.</li>
 *   <li>user2 — approver: card level 1 of user1's department (SEED sets it on the web, iOS {@code setCardLevels});
 *       rejects and approves user1's card request and receipts.</li>
 *   <li>user3 — coordinator of user1's department for AEC-30…33 (must be in that department: the web's coordinator
 *       picker lists only its users, SettingsPage.jsx coordPickerItems); for AEC-32 also level-1 approver beside user2,
 *       to check that a coordinator who is the level-1 approver approves that level by coding. The web sets both for
 *       the run and puts them back.</li>
 * </ul>
 * Every accountant step runs on the web, by the suite, with the iOS kit's web steps
 * ({@code ios-e2e/card-expenses/web-steps.js}) and {@code tools/web-steps/expense-cards.mjs}. A web step that
 * can't be done FAILS the case with the web's words.
 *
 * <p>User rule (22 Nov): the BS control code is required when a card is ACTIVATED, not when it is submitted for
 * approval (the web app does the reverse: CardRegisterPage.jsx handleSaveDetails / the request form refuse a blank
 * code; the Activate dialog has none). So the web review and the accountant request submit without a code, and the
 * activation expects to be asked for one; when the app refuses / doesn't ask, the case FAILS saying what was seen
 * ("soft": it fills the code and the chain carries on, then fails at the end).
 *
 * <p>Data (user decisions, 21–22 Nov; writes need ZILLIT_ALLOW_DATA_CHANGES=true; what can't be undone stays):
 * <ul>
 *   <li>SEED gives Viewing (user1, user2, user3), the kit settings (both overrides on, coordinator coding off, a
 *       card provider) and user1's department's card level 1 = user2. Kept, as on iOS.</li>
 *   <li>Cards (iOS ICE-02…05, web CE-02…07): the web suspends user1's active card (iOS rule, it stays suspended);
 *       user1 requests the run's card, edits it, the web reviews it, user2 rejects it, user1 re-submits, the web
 *       reviews it again and user2 APPROVES it (AEC-07); the web activates it as digital (AEC-09), then assigns it a
 *       physical number (AEC-25). It is user1's card for the run's receipts. A second request is made and deleted
 *       (AEC-08). The web suspends and reactivates the run's card (AEC-26/28); while it is suspended the web requests a
 *       card for user1, user2 approves it and the web activates it as physical straight away, then suspends it (AEC-27,
 *       one live card; it stays). The request cap is set for the run and put back (AEC-29).</li>
 *   <li>Receipts (the user's images, pushed to Pictures/e2e-card-&lt;key&gt;/ and kept; this run's days — the web
 *       kit's runDates; vendor "&lt;shop&gt; · e2e Android &lt;run&gt;"): Harrow Lane (with "Request top-up"),
 *       Greenfield, Weavers (deleted), the Northgate line sent to user1, Bella Forno uploaded after its statement line,
 *       Fenwick and Crown coded by coordinators. Harrow is posted, Crown approved: they stay. The SWEEP deletes this
 *       run's uploads that are still deletable.</li>
 *   <li>Top-ups (iOS ICE-20…22, web CE-20…23): 10 requested and topped up, the 18.25 restore from Harrow's
 *       "Request top-up" part-topped-up, 5 requested and skipped. They stay.</li>
 *   <li>Never done: Query messages, Confirm / Flag Personal / Dismiss, receipt "⚡ Override", bulk approve.</li>
 * </ul>
 * Run state: {@code ~/Downloads/zillit-e2e/android-card-expenses/kit-state.json}.
 *
 * <p>Not on Android: the accountant console (the Tools tile always opens the crew view:
 * CardExpenseLandingActivity.kt:225 {@code isAccountant && !enteredAsTool}); card Override and Return to Approval
 * (web CE-06; CardApprovalFragment.kt:1581-1604 offers only Reject / Approve); the request cap on the request form
 * (CardUserCardsFragment.kt:2510-2523 checks only limit &gt; 0, a reason and a currency; RequestCap.kt is read by
 * the cash float form only) — AEC-29 still runs and fails saying what the phone did. Android shows the "+" request
 * button even while a card is active, shows no rejection reason on receipts, and re-submits an edited request as
 * "requested".
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ExpenseCardsTest extends RoleSuiteTest {

    /** The iOS kit whose web-steps.js the web steps come from. */
    private static final String IOS_KIT = "card-expenses";
    /** This repo's extra web steps (tools/web-steps/expense-cards.mjs). */
    private static final String STEPS = "./expense-cards.mjs";
    /** Android run state: ~/Downloads/zillit-e2e/android-card-expenses/kit-state.json. */
    private static final String KIT = "android-card-expenses";

    /** One of the user's receipt images, typed as it reads (no OCR). Pushed to Pictures/&lt;album&gt;. */
    private record Receipt(String key, String file, String shop, double total, int daysBack) {
        String album() {
            return "e2e-card-" + key;
        }

        String amount() {
            return String.format(Locale.UK, "%.2f", total);
        }
    }

    private static final Receipt HARROW = new Receipt("harrow", "01-harrow-lane-coffee-house.png", "Harrow Lane Coffee House", 18.25, 0);
    private static final Receipt WEAVERS = new Receipt("weavers", "22-weavers-bakery.png", "Weavers Bakery", 13.50, 1);
    private static final Receipt GREENFIELD = new Receipt("greenfield", "02-greenfield-market.png", "Greenfield Market", 13.00, 2);
    /** AEC-18's receipt: an image no web / iOS kit uses (the web kit's g1 imports Pennine 57.24 on its own card). */
    private static final Receipt BELLA = new Receipt("bellaforno", "13-bella-forno-pizzeria.png", "Bella Forno Pizzeria", 36.30, 3);
    private static final Receipt NORTHGATE = new Receipt("northgate", "05-northgate-pharmacy.png", "Northgate Pharmacy", 24.49, 4);
    private static final Receipt FENWICK = new Receipt("fenwick", "26-fenwick-newsagent.png", "Fenwick Newsagent", 18.89, 5);
    private static final Receipt CROWN = new Receipt("crown", "29-crown-barbers.png", "Crown Barbers", 40.50, 6);
    /** The three uploads of AEC-11. */
    private static final List<Receipt> RECEIPTS = List.of(HARROW, GREENFIELD, WEAVERS);
    private static final List<Receipt> ALL = List.of(HARROW, WEAVERS, GREENFIELD, BELLA, NORTHGATE, FENWICK, CROWN);

    private int run = -1;
    private Map<String, LocalDate> days;
    private List<String> startActive = new ArrayList<>();
    private String kitLast4;
    private String cardCurrency;
    private String dept;
    private boolean requested, edited, cardRejected, cardApproved, uploaded, approved, receiptRejected, statementImported,
            northgateSent, posted, codingReady;
    private String northgateSaid = "not sent";

    @Override
    protected List<Slot> slots() {
        return List.of(
                new Slot("user1", "Crew card holder: requests cards, uploads and deletes receipts, asks for top-ups"),
                new Slot("user2", "Approver: card level 1 of user1's department (SEED sets it on the web)"),
                new Slot("user3", "Coordinator in user1's department for AEC-30…33 (the web sets it for the run and puts it back)"));
    }

    // ================================================================ run data

    /** This run's number (android-card-expenses runCounter, taken once). */
    private int run() {
        if (run < 0) {
            Object n = KitState.read(KIT).get("runCounter");
            run = (n instanceof Number x ? x.intValue() : 0) + 1;
            KitState.patch(KIT, Map.of("runCounter", run));
        }
        return run;
    }

    private String tag() {
        return "e2e Android " + run();
    }

    private String vendor(Receipt r) {
        return r.shop() + " · " + tag();
    }

    /**
     * This run's receipt / statement days, as the web kit's runDates (user, 22 Nov: never today, so no statement
     * repeats): n from the web kit's own counter ({@code ~/Downloads/zillit-e2e/card-expenses → runCounter}, moved
     * on by one, so web and Android runs never take the same n), base = yesterday − (n % 150), each receipt
     * {@code daysBack} before it. Kept in the Android kit-state for the run.
     */
    private LocalDate day(Receipt r) {
        if (days == null) {
            Map<String, Object> saved = kitMap("days");
            if (saved != null && saved.get("run") instanceof Number n && n.intValue() == run() && saved.get("base") != null) {
                LocalDate base = LocalDate.parse(String.valueOf(saved.get("base")));
                days = new LinkedHashMap<>();
                for (Receipt x : ALL) days.put(x.key(), base.minusDays(x.daysBack()));
            } else {
                Object c = KitState.read("card-expenses").get("runCounter");
                int n = c instanceof Number x ? x.intValue() : 0;
                KitState.patch("card-expenses", Map.of("runCounter", n + 1));
                LocalDate base = LocalDate.now().minusDays(1 + (n % 150));
                days = new LinkedHashMap<>();
                for (Receipt x : ALL) days.put(x.key(), base.minusDays(x.daysBack()));
                Map<String, Object> rec = new LinkedHashMap<>();
                rec.put("run", run());
                rec.put("counter", n);
                rec.put("base", base.toString());
                days.forEach((k, v) -> rec.put(k, v.toString()));
                kit("days", rec);
                System.out.println(">>> run " + run() + " receipt days (web counter " + n + "): " + days);
            }
        }
        return days.get(r.key());
    }

    /** The receipt's merchant in a list: its description, or the statement line's "<SHOP> E2E ANDROID <run>". */
    private String merchantRegex(Receipt r) {
        return "(?is).*" + Pattern.quote(r.shop()) + ".*e2e android " + run() + "(?!\\d).*";
    }

    /** The run's card limit (400…499), edited to 300…399; the deleted request 200…299; the web's request 600…699. */
    private int requestLimit() {
        return 400 + run() % 100;
    }

    private int editedLimit() {
        return requestLimit() - 100;
    }

    private int currentLimit() {
        return edited ? editedLimit() : requestLimit();
    }

    private int deleteLimit() {
        return 200 + run() % 100;
    }

    private int accountantLimit() {
        return 600 + run() % 100;
    }

    /** A request row: "•••• ••••", this limit, "proposed limit". */
    private static Predicate<List<String>> requestRow(int limit) {
        return r -> ExpenseCardsPage.last4(r).isEmpty() && r.contains("proposed limit") && ExpenseCardsPage.showsLimit(r, limit);
    }

    private static Predicate<List<String>> activeRow(String last4) {
        return r -> last4.equals(ExpenseCardsPage.last4(r)) && ExpenseCardsPage.isActive(r);
    }

    private static Predicate<List<String>> cardRowOf(String last4) {
        return r -> last4.equals(ExpenseCardsPage.last4(r));
    }

    /** A Luhn-valid 16-digit test card number (Visa test range 400000…), different each time — iOS testCardNumber. */
    private static String testCardNumber() {
        String ms = String.valueOf(System.nanoTime());
        String body = "400000" + ms.substring(ms.length() - 9);
        int sum = 0;
        for (int i = 0; i < body.length(); i++) {
            int d = body.charAt(body.length() - 1 - i) - '0';
            if (i % 2 == 0) {
                d *= 2;
                if (d > 9) d -= 9;
            }
            sum += d;
        }
        return body + (10 - sum % 10) % 10;
    }

    private static void kit(String key, Object value) {
        Map<String, Object> m = new HashMap<>();
        m.put(key, value);
        KitState.patch(KIT, m);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> kitMap(String key) {
        Object o = KitState.read(KIT).get(key);
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    private static List<String> strings(Object o) {
        List<String> out = new ArrayList<>();
        if (o instanceof List<?> l) for (Object x : l) if (x != null) out.add(String.valueOf(x));
        return out;
    }

    private static boolean ok(Map<String, Object> res) {
        return Boolean.TRUE.equals(res.get("ok"));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> kitList(String key) {
        Object o = KitState.read(KIT).get(key);
        List<Map<String, Object>> out = new ArrayList<>();
        if (o instanceof List<?> l) for (Object x : l) if (x instanceof Map<?, ?> m) out.add(new LinkedHashMap<>((Map<String, Object>) m));
        return out;
    }

    private void remember(String key, Map<String, Object> entry) {
        List<Map<String, Object>> list = kitList(key);
        entry.put("run", run());
        list.add(entry);
        kit(key, list);
    }

    private static void forget(String key, String field, Object value) {
        List<Map<String, Object>> list = kitList(key);
        list.removeIf(e -> e.get(field) instanceof Number a && value instanceof Number b
                ? Math.abs(a.doubleValue() - b.doubleValue()) < 0.001
                : Objects.equals(String.valueOf(e.get(field)), String.valueOf(value)));
        kit(key, list);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private List<Map<String, Object>> ofThisRun(String key) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (run < 0) return out;
        for (Map<String, Object> e : kitList(key)) if (e.get("run") instanceof Number n && n.intValue() == run) out.add(e);
        return out;
    }

    private void recordReceipt(Receipt r) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("vendor", vendor(r));
        e.put("amount", r.amount());
        remember("openReceipts", e);
    }

    private void recordRequest(int limit, String what) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("limit", limit);
        e.put("what", what);
        remember("openRequests", e);
    }

    private void recordTopUp(double amount, String what) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("amount", amount);
        e.put("what", what);
        remember("openTopUps", e);
    }

    private static final Map<String, String> SYMBOLS = Map.of("€", "EUR", "£", "GBP", "$", "USD", "₹", "INR", "A$", "AUD", "C$", "CAD");

    /** The currency code of an active card row's balance ("€481.75" → EUR), or null. */
    private static String currencyOf(List<List<String>> rows) {
        for (List<String> r : rows) {
            if (!ExpenseCardsPage.isActive(r)) continue;
            for (String t : r) {
                if (t.contains(".") && !Double.isNaN(ExpenseCardsPage.money(t))) {
                    String code = SYMBOLS.get(ExpenseCardsPage.symbol(t));
                    if (code != null) return code;
                }
            }
        }
        return null;
    }

    private String currency() {
        return cardCurrency == null ? "EUR" : cardCurrency;
    }

    // ================================================================ navigation

    private ExpenseCardsPage landing(Phone p) {
        openTool(p, ExpenseCardsPage.TOOL_NAMES);
        ExpenseCardsPage ec = new ExpenseCardsPage(p.driver);
        assertTrue(ec.waitLanding(Duration.ofSeconds(45)), p.slot + ": Production Expense Cards should open on its tiles. Screen: "
                + ec.describeScreen());
        return ec;
    }

    /** The landing right after the web changed rights / settings: the Tools row can reach the device late — one relaunch, then again. */
    private ExpenseCardsPage landingAfterRights(Phone p) {
        try {
            return landing(p);
        } catch (AssertionError e) {
            p.relaunch();
            return landing(p);
        }
    }

    private ExpenseCardsPage cards(Phone p) {
        ExpenseCardsPage ec = landing(p);
        assertTrue(ec.openTile(CARD, CARD), p.slot + ": the \"Card\" tile should open \"Card\". Screen: " + ec.describeScreen());
        assertTrue(ec.waitCards(Duration.ofSeconds(45)), p.slot + ": the Card list should load (\"All (n)\" or \"No cards found\"). Screen: "
                + ec.describeScreen());
        return ec;
    }

    private ExpenseCardsPage receipts(Phone p) {
        ExpenseCardsPage ec = landing(p);
        assertTrue(ec.openTile(TRANSACTIONS, TRANSACTIONS), p.slot + ": \"My Transactions\" should open. Screen: " + ec.describeScreen());
        assertTrue(ec.waitReceipts(Duration.ofSeconds(45)), p.slot + ": My Transactions should load (\"N receipts\"). Screen: "
                + ec.describeScreen());
        return ec;
    }

    private ExpenseCardsPage extension(Phone p) {
        ExpenseCardsPage ec = landing(p);
        assertTrue(ec.openTile(EXTENSION, EXTENSION), p.slot + ": \"Card Extension\" should open. Screen: " + ec.describeScreen());
        assertTrue(ec.waitExtension(Duration.ofSeconds(45)), p.slot + ": Card Extension should load. Screen: " + ec.describeScreen());
        return ec;
    }

    private ExpenseCardsPage queue(Phone p) {
        ExpenseCardsPage ec = landing(p);
        requireRole(ec.hasQueueTile(Duration.ofSeconds(15)), p.who().name()
                + " has no \"Approval Queue\" tile (card level 1 of user1's department)");
        assertTrue(ec.openTile(QUEUE, QUEUE), p.slot + ": \"Approval Queue\" should open. Screen: " + ec.describeScreen());
        assertTrue(ec.waitQueue(Duration.ofSeconds(45)), p.slot + ": the Approval Queue should load (\"Cards\" / \"Receipts / Transactions\"). Screen: "
                + ec.describeScreen());
        return ec;
    }

    private ExpenseCardsPage codingQueue(Phone p) {
        ExpenseCardsPage ec = landingAfterRights(p);
        boolean tile = ec.hasText(ExpenseCardsPage.CODING_SUB, Duration.ofSeconds(20));
        assertTrue(tile, p.slot + " (" + p.who().name() + ") has no \"Pending Coding\" tile — the web made them a coordinator of " + dept
                + " with coding required. Tiles: " + ec.tiles());
        assertTrue(ec.openTile(CODING, ExpenseCardsPage.CODING_QUEUE), p.slot + ": \"Pending Coding\" should open \"Coding Queue\". Screen: "
                + ec.describeScreen());
        assertTrue(ec.waitCodingQueue(Duration.ofSeconds(45)), p.slot + ": the Coding Queue should load. Screen: " + ec.describeScreen());
        return ec;
    }

    /** The card user1's receipts go on: the run's card (AEC-09), else user1's active card. "" when none. */
    private String kitCard() {
        if (kitLast4 != null && !kitLast4.isEmpty()) return kitLast4;
        ExpenseCardsPage ec = cards(phone("user1"));
        List<List<String>> active = ec.allCardRows().stream().filter(ExpenseCardsPage::isActive).toList();
        String saved = String.valueOf(KitState.read(KIT).getOrDefault("kitCard", ""));
        for (List<String> r : active) {
            if (ExpenseCardsPage.last4(r).equals(saved)) kitLast4 = saved;
        }
        if (kitLast4 == null && !active.isEmpty()) kitLast4 = ExpenseCardsPage.last4(active.get(0));
        if (cardCurrency == null) cardCurrency = currencyOf(active);
        return kitLast4 == null ? "" : kitLast4;
    }

    /** user1's department (SEED read it from "Request New Card"; read again when SEED didn't run here). */
    private String dept() {
        if (dept != null && !dept.isBlank()) return dept;
        Map<String, Object> seed = kitMap("seed");
        if (seed != null && seed.get("department") != null) return dept = String.valueOf(seed.get("department"));
        ExpenseCardsPage ec = cards(phone("user1"));
        assertTrue(ec.openRequestSheet(), "\"+\" should open \"Request New Card\". Screen: " + ec.describeScreen());
        dept = ec.sheetValueAfter("Department");
        ec.tapInSheet("Cancel");
        assertFalse(dept.isBlank(), "Couldn't read user1's department from \"Request New Card\"");
        return dept;
    }

    /** "CARD LIMIT" and "AVAILABLE" on the card's Card Details: {limit, available}. */
    private double[] money(Phone p, String last4) {
        ExpenseCardsPage ec = cards(p);
        assertTrue(ec.openCardRow(activeRow(last4)), "user1's active card •••• " + last4 + " should open Card Details. Screen: "
                + ec.describeScreen());
        double limit = ExpenseCardsPage.money(ec.detailValue("CARD LIMIT"));
        double avail = ExpenseCardsPage.money(ec.detailValue("AVAILABLE"));
        System.out.println(">>> •••• " + last4 + " CARD LIMIT " + limit + " · AVAILABLE " + avail);
        ec.toolbarBack();
        return new double[]{limit, avail};
    }

    private double available(Phone p, String last4) {
        return money(p, last4)[1];
    }

    private static double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }

    /** user1 requests a card on the phone (limit, reason); the currency as pre-filled, else the card's. */
    private void phoneRequest(ExpenseCardsPage ec, int limit, String reason) {
        assertTrue(ec.openRequestSheet(), "\"+\" should open \"Request New Card\" (Android always offers it). Screen: " + ec.describeScreen());
        if (ec.waitCurrencyPrefill(Duration.ofSeconds(6)).isEmpty()) {
            assertTrue(ec.pickCurrency(currency()), "No default currency: \"Select Currency\" should give " + currency() + ". Screen: "
                    + ec.describeScreen());
        }
        assertTrue(ec.typeHint(ExpenseCardsPage.LIMIT_HINT, String.valueOf(limit)), "Proposed Limit should take " + limit);
        assertTrue(ec.typeHint(ExpenseCardsPage.REASON_HINT, reason), "Reason should take the text");
        assertTrue(ec.tapInSheet("Submit Request"), "\"Submit Request\" should be in the sheet");
    }

    /** user1 deletes a requested / pending / rejected card from its trash icon ("Delete Card?" → "Delete"). */
    private boolean phoneDelete(ExpenseCardsPage ec, Predicate<List<String>> which) {
        return ec.tapCardRowTrash(which) && ec.sheetOpen(ExpenseCardsPage.DELETE_SHEET, Duration.ofSeconds(8))
                && ec.tapInSheet("Delete") && ec.waitSheetGone(ExpenseCardsPage.DELETE_SHEET, Duration.ofSeconds(8))
                && ec.waitCardRowGone(which, Duration.ofSeconds(25));
    }

    /** Fills one upload block: file (Image Gallery → the receipt's album), this run's day, amount, vendor. */
    private void fillBlock(ExpenseCardsPage ec, Phone p, Receipt r, String n) {
        assertTrue(ec.attachFromGallery(r.album(), p::dismissPermissionPrompts), n + ": Image Gallery → album " + r.album()
                + " → its photo should attach. Screen: " + ec.describeScreen());
        LocalDate d = day(r);
        assertTrue(ec.openDatePicker() && ec.pickDate(d) && ec.confirmDatePicker(), n + ": the date picker should give " + d
                + ". Screen: " + ec.describeScreen());
        assertTrue(ec.sheetShowsDate(d), n + ": the date field should read " + d + " (dd-MM-yyyy). Sheet: " + ec.sheetTexts());
        assertTrue(ec.typeHint(ExpenseCardsPage.AMOUNT_HINT, r.amount()), n + ": the amount should take " + r.amount());
        assertTrue(ec.typeHint(ExpenseCardsPage.VENDOR_HINT, vendor(r)), n + ": the vendor should take \"" + vendor(r) + "\"");
    }

    /** user1 uploads these receipts in one batch on the run's card; each recorded for the SWEEP. */
    private void upload(Phone p, List<Receipt> list, String last4) {
        pushReceiptImages(p);
        list.forEach(this::day);
        ExpenseCardsPage ec = receipts(p);
        assertTrue(ec.uploadFabShown(Duration.ofSeconds(10)), "\"⬆\" should show with an active card. Screen: " + ec.describeScreen());
        assertTrue(ec.openUploadSheet(), "\"⬆\" should open \"Upload Receipts\". Screen: " + ec.describeScreen());
        assertTrue(ec.chooseUploadCard(last4), "The upload should go on •••• " + last4 + ". Sheet: " + ec.sheetTexts());
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) assertTrue(ec.addAnotherReceipt(), "\"+ Add Another Receipt\" should add receipt " + (i + 1));
            fillBlock(ec, p, list.get(i), "Receipt " + (i + 1) + " (" + list.get(i).shop() + ")");
        }
        assertTrue(ec.tapSubmit(list.size()), "\"Submit " + list.size() + " Receipt(s)\" should be tappable. Sheet: " + ec.sheetTexts());
        assertTrue(ec.waitSheetGone(ExpenseCardsPage.UPLOAD_SHEET, Duration.ofSeconds(150)),
                "The files go to S3 and the batch is sent: the sheet closes (\"Receipts submitted successfully\"). Sheet: " + ec.sheetTexts());
        list.forEach(this::recordReceipt);
    }

    private Map<String, Object> line(Receipt r, String last4) {
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("date", day(r).toString());
        l.put("shop", r.shop());
        l.put("total", r.total());
        l.put("last4", last4);
        return l;
    }

    private String statementDir() {
        return Paths.get("build", "web-steps", "card-statements").toAbsolutePath().toString();
    }

    /** The receipt's row on user1's My Transactions (searched by amount), reopening the list between tries. */
    private List<String> receiptRow(Phone p, Receipt r, int tries) {
        for (int i = 0; i < tries; i++) {
            ExpenseCardsPage ec = receipts(p);
            ec.setSearch(r.amount());
            List<String> row = ec.receiptRowTextsMatching(merchantRegex(r));
            if (row != null) return row;
            sleep(4000);
        }
        return null;
    }

    // ================================================================ receipt images on the device

    private record Adb(int exit, String out) {
    }

    private static String adbPath() {
        String c = Config.get("zillit.adb");
        return c.isEmpty() ? Paths.get(System.getProperty("user.home"), "Library", "Android", "sdk", "platform-tools", "adb").toString() : c;
    }

    private static Adb adb(Phone p, String... args) {
        List<String> cmd = new ArrayList<>();
        cmd.add(adbPath());
        if (p.udid != null && !p.udid.isBlank() && !"default".equals(p.udid)) {
            cmd.add("-s");
            cmd.add(p.udid);
        }
        cmd.addAll(Arrays.asList(args));
        try {
            Process pr = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            if (!pr.waitFor(90, TimeUnit.SECONDS)) {
                pr.destroyForcibly();
                return new Adb(-1, "timed out: " + String.join(" ", cmd));
            }
            return new Adb(pr.exitValue(), new String(pr.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim());
        } catch (IOException e) {
            return new Adb(-1, e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Adb(-1, "interrupted");
        }
    }

    /** The image: src/test/resources/fixtures, zillit.receiptImagesDir, or ~/Downloads/receipt-images (the kits' own). */
    private static Path receiptSource(String file) {
        List<Path> where = new ArrayList<>();
        where.add(Paths.get("src", "test", "resources", "fixtures", file));
        String dir = Config.get("zillit.receiptImagesDir");
        if (!dir.isEmpty()) where.add(Paths.get(dir, file));
        where.add(Paths.get(System.getProperty("user.home"), "Downloads", "receipt-images", file));
        for (Path w : where) if (Files.isRegularFile(w)) return w.toAbsolutePath();
        return null;
    }

    /** Pushes each receipt image to /sdcard/Pictures/e2e-card-&lt;key&gt;/ (its own gallery album) unless already there; kept. */
    private void pushReceiptImages(Phone p) {
        for (Receipt r : ALL) {
            String dst = "/sdcard/Pictures/" + r.album() + "/" + r.file();
            Adb ls = adb(p, "shell", "ls", dst);
            if (ls.exit() == 0 && ls.out().contains(r.file()) && !ls.out().contains("No such file")) continue;
            Path src = receiptSource(r.file());
            assertNotNull(src, "Receipt image " + r.file() + " not found (src/test/resources/fixtures, zillit.receiptImagesDir or ~/Downloads/receipt-images)");
            adb(p, "shell", "mkdir", "-p", "/sdcard/Pictures/" + r.album());
            Adb push = adb(p, "push", src.toString(), dst);
            assertEquals(0, push.exit(), "adb push " + r.file() + " to " + p.udid + " failed: " + push.out());
            adb(p, "shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", "file://" + dst);
            System.out.println(">>> pushed " + r.file() + " → " + dst);
        }
    }

    // ================================================================ SEED (web)

    @Test
    @Order(0)
    @DisplayName("SEED · On the web: user1, user2 (and user3) get Production Expense Cards Viewing; \"Accountant Override — Card Requests\" / \"— Receipts\" on, \"Require Coordinator Coding\" off, a card provider; user1's department's card level 1 = user2 (kept)")
    void seed() {
        requireDataChanges("gives card Viewing, sets the card settings and user1's department's card level 1 on the web");
        Map<String, Object> u1 = person("user1");
        Map<String, Object> u2 = person("user2");
        List<WebSteps.Step> steps = new ArrayList<>(List.of(
                step("ensureViewing", u1),
                WebSteps.from(STEPS, "ensureViewingOf", u2),
                step("setKitSettings")));
        if (slotConfigured("user3")) steps.add(WebSteps.from(STEPS, "ensureViewingOf", person("user3")));
        List<Object> r = web(IOS_KIT, "SEED · rights and settings", steps.toArray(new WebSteps.Step[0]));
        Map<String, Object> rights = asMap(r.get(0));
        assertTrue(Boolean.TRUE.equals(asMap(rights.get("after")).get("Viewing")),
                "user1 has no Viewing on Production Expense Cards after the web step: " + rights);
        System.out.println(">>> SEED user2 rights: " + r.get(1) + " · settings: " + r.get(2) + (r.size() > 3 ? " · user3 rights: " + r.get(3) : ""));

        // user1's department, from their own Card screen ("Request New Card" → Department), as iOS reads it.
        ExpenseCardsPage ec = landingAfterRights(phone("user1"));
        assertTrue(ec.openTile(CARD, CARD), "The \"Card\" tile should open. Screen: " + ec.describeScreen());
        assertTrue(ec.waitCards(Duration.ofSeconds(45)), "The Card list should load. Screen: " + ec.describeScreen());
        assertTrue(ec.openRequestSheet(), "\"+\" should open \"Request New Card\". Screen: " + ec.describeScreen());
        dept = ec.sheetValueAfter("Department");
        ec.tapInSheet("Cancel");
        assertFalse(dept.isBlank(), "Couldn't read user1's department from \"Request New Card\". Sheet: " + ec.sheetTexts());

        // Saved only when the department's row changed since the kit's last save (cardLevelsOnce, parent session 25 Nov:
        // an unchanged SEED is skipped; setCardLevels re-saved every run, so the SEED cache never applied to it).
        Map<String, Object> last = kitMap("seed");
        String expect = last != null && dept.equals(String.valueOf(last.get("department")))
                && String.valueOf(u2.get("name")).equals(String.valueOf(asMap(last.get("user2")).get("name")))
                ? String.valueOf(asMap(last.get("levelsAfter")).getOrDefault("text", "")) : "";
        List<Object> lv = web(IOS_KIT, "SEED · card levels", WebSteps.from(STEPS, "cardLevelsOnce", dept, List.of(u2), expect));
        Map<String, Object> levels = asMap(lv.get(0));
        String saved = String.valueOf(levels.get("saved"));
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("user1", u1);
        rec.put("user2", u2);
        rec.put("department", dept);
        rec.put("user1Rights", rights);
        rec.put("user2Rights", r.get(1));
        rec.put("settings", r.get(2));
        rec.put("levelsBefore", levels.get("before"));
        rec.put("levelsAfter", levels.get("after"));
        rec.put("at", java.time.Instant.now().toString());
        kit("seed", rec);
        assertTrue(saved.matches("(?is).*(saved successfully|builder closed|already as wanted).*"), dept + "'s card levels were not saved: " + saved);
        seeded = true;
    }

    // ================================================================ cards

    @Test
    @Order(1)
    @DisplayName("AEC-00 · Who is logged in: user1 (card holder), user2 (approver) and user3 (coordinator) read from Settings — different users")
    void whoIsLoggedIn() {
        Phone a = phone("user1");
        Phone b = phone("user2");
        System.out.println(">>> user1 = " + a.who() + " · user2 = " + b.who());
        assertFalse(a.who().samePersonAs(b.who()), "user1 and user2 must be different users");
        if (slotConfigured("user3")) System.out.println(">>> user3 = " + phone("user3").who());
        boolean seniorAdmin = b.who().admin() && b.who().designation().matches("(?i).*(production accountant|financial controller).*");
        if (seniorAdmin) {
            System.out.println("!!! user2 is a senior accountant and project admin: Android's Approval Queue skips the Cards tab "
                    + "for them (receipts only), so AEC-06 / AEC-07 can't find user1's request");
        }
    }

    @Test
    @Order(2)
    @DisplayName("AEC-01 · The screens: user1 sees \"My Transactions\", \"Card\", \"Card Extension\"; user2 also \"Approval Queue\" (\"Receipts awaiting approval\")")
    void tiles() {
        ExpenseCardsPage ec = landing(phone("user1"));
        List<String> mine = ec.tiles();
        System.out.println(">>> user1 tiles: " + mine);
        for (String t : List.of(TRANSACTIONS, CARD, EXTENSION)) {
            assertTrue(mine.contains(t), "user1 should have the \"" + t + "\" tile. Tiles: " + mine + ". Screen: " + ec.describeScreen());
        }
        if (mine.contains(QUEUE)) System.out.println(">>> user1 also approves somewhere (Approval Queue tile)");
        if (mine.contains(CODING)) System.out.println("!!! \"Pending Coding\" shows: \"Require Coordinator Coding\" is on (SEED turns it off)");
        screenshot("expense-cards-tiles-user1");

        Phone p2 = phone("user2");
        ExpenseCardsPage ap = landing(p2);
        boolean queue = ap.hasQueueTile(Duration.ofSeconds(15));
        System.out.println(">>> user2 tiles: " + ap.tiles());
        requireRole(queue, p2.who().name() + " has no \"Approval Queue\" tile (card level 1 of user1's department)");
    }

    @Test
    @Order(3)
    @DisplayName("AEC-02 · Card (user1): \"All (n)\"; a search that finds nothing → \"No cards found\"; an active card → \"Card Details\" (CARD LIMIT, AVAILABLE, TOTAL SPENT, UTILISATION) → \"📜 History\" → \"Card History · ····<last four>\"")
    void cardTab() {
        Phone p = phone("user1");
        ExpenseCardsPage ec = cards(p);
        int all = ec.allCount();
        System.out.println(">>> Card: All (" + all + ")");
        assertTrue(all >= 0, "The \"All (n)\" pill should show. Screen: " + ec.describeScreen());
        assertTrue(ec.setSearch("zz e2e android none " + System.currentTimeMillis() % 100000), "The search field should take text");
        assertTrue(ec.hasText(ExpenseCardsPage.NO_CARDS, Duration.ofSeconds(8)), "A search that matches nothing shows \"No cards found\". Screen: "
                + ec.describeScreen());
        ec.setSearch("");
        assertTrue(ec.waitCards(Duration.ofSeconds(20)), "The list comes back when the search is cleared");

        List<List<String>> rows = ec.allCardRows();
        rows.forEach(r -> System.out.println(">>>   card " + ExpenseCardsPage.cardPill(r) + " " + r));
        startActive = rows.stream().filter(ExpenseCardsPage::isActive).map(ExpenseCardsPage::last4).toList();
        cardCurrency = currencyOf(rows);
        if (startActive.isEmpty()) {
            System.out.println(">>> user1 holds no active card now (AEC-09 activates the run's card)");
            return;
        }
        String last4 = startActive.get(0);
        assertTrue(ec.openCardRow(activeRow(last4)), "The active card •••• " + last4 + " should open \"Card Details\". Screen: " + ec.describeScreen());
        for (String label : List.of("CARD LIMIT", "AVAILABLE", "TOTAL SPENT", "UTILISATION")) {
            assertTrue(ec.hasText(label, Duration.ofSeconds(3)), "Card Details of a live card shows " + label + ". Screen: " + ec.describeScreen());
        }
        String history = ec.openCardHistory();
        assertEquals("Card History · ····" + last4, history, "\"📜 History\" opens the card's history sheet. Screen: " + ec.describeScreen());
        ec.waitTextGone("Loading history...", Duration.ofSeconds(15));
        System.out.println(">>> history: " + ec.sheetTexts());
        ec.closeSheet(history);
        ec.toolbarBack();
        screenshot("expense-cards-card-tab");
    }

    @Test
    @Order(4)
    @DisplayName("AEC-03 · \"Request New Card\" checks, nothing sent: Card Holder, Department, Card Currency, Proposed Limit, Reason, the accounts-team note; \"Submit Request\" with nothing / with only a limit stays open; Cancel")
    void requestFormChecks() {
        Phone p = phone("user1");
        ExpenseCardsPage ec = cards(p);
        int before = ec.allCount();
        assertTrue(ec.openRequestSheet(), "\"+\" should open \"Request New Card\". Screen: " + ec.describeScreen());
        for (String label : List.of("Card Holder", "Department", "Card Currency", "Reason")) {
            assertTrue(ec.sheetShows(label), "The request form shows \"" + label + "\". Sheet: " + ec.sheetTexts());
        }
        assertTrue(ec.sheetShowsMatching("^Proposed Limit( \\(.+\\))?$"), "The request form shows \"Proposed Limit\". Sheet: " + ec.sheetTexts());
        assertTrue(ec.sheetShowsContaining(ExpenseCardsPage.REQUEST_INFO, Duration.ofSeconds(2)),
                "The request form says it goes to the accounts team. Sheet: " + ec.sheetTexts());
        String holder = ec.sheetValueAfter("Card Holder");
        if (!holder.equalsIgnoreCase(p.who().name())) System.out.println("!!! Card Holder reads '" + holder + "', Settings says '" + p.who().name() + "'");
        assertTrue(ec.tapInSheet("Submit Request"), "\"Submit Request\" should be in the sheet");
        assertTrue(ec.sheetOpen(ExpenseCardsPage.REQUEST_SHEET, Duration.ofSeconds(3)),
                "With nothing filled the request is refused (\"Enter a valid limit\"): the sheet stays open");
        assertTrue(ec.typeHint(ExpenseCardsPage.LIMIT_HINT, "500"), "The Proposed Limit field should take 500");
        assertTrue(ec.tapInSheet("Submit Request"), "\"Submit Request\" should be in the sheet");
        assertTrue(ec.sheetOpen(ExpenseCardsPage.REQUEST_SHEET, Duration.ofSeconds(3)),
                "Without a reason the request is refused (\"All fields required\"): the sheet stays open");
        assertTrue(ec.tapInSheet("Cancel"), "\"Cancel\" should be in the sheet");
        assertTrue(ec.waitSheetGone(ExpenseCardsPage.REQUEST_SHEET, Duration.ofSeconds(6)), "Cancel closes the sheet");
        ec = cards(p);
        assertEquals(before, ec.allCount(), "Nothing was sent: \"All (n)\" is unchanged");
    }

    @Test
    @Order(5)
    @DisplayName("AEC-04 · user1 requests the run's card (the web suspends user1's active card first — iOS rule, it stays suspended): \"Submit Request\" → REQUESTED \"•••• ••••\" with \"proposed limit\" and \"Edit\"; Card Details \"Requested\", PROPOSED LIMIT, JUSTIFICATION")
    void requestCard() {
        requireDataChanges("requests a card for user1; the web suspends user1's active card first (iOS rule)");
        Phone p = phone("user1");
        String holder = p.who().name();
        List<Object> s = web(IOS_KIT, "AEC-04 · suspend user1's active card", step("suspendActive", holder));
        String suspended = String.valueOf(s.get(0) == null ? "" : s.get(0)).trim();
        if (!suspended.isEmpty()) {
            Matcher m = Pattern.compile("(?:[•*·]\\s*){2,}(\\d{4})(?!\\d)").matcher(suspended);
            Map<String, Object> rec = new LinkedHashMap<>();
            rec.put("last4", m.find() ? m.group(1) : (startActive.size() == 1 ? startActive.get(0) : ""));
            rec.put("text", suspended.length() > 160 ? suspended.substring(0, 160) : suspended);
            remember("suspendedCards", rec);
            System.out.println(">>> web suspended user1's card ••••" + rec.get("last4") + " (stays suspended): " + rec.get("text"));
        } else {
            System.out.println(">>> user1 had no active card to suspend");
        }
        int limit = requestLimit();
        String reason = "e2e Android card request " + run();
        ExpenseCardsPage ec = cards(p);
        phoneRequest(ec, limit, reason);
        assertTrue(ec.waitSheetGone(ExpenseCardsPage.REQUEST_SHEET, Duration.ofSeconds(10)),
                "\"Submit Request\" should close the sheet (\"Card requested\"). Sheet: " + ec.sheetTexts());
        recordRequest(limit, "the run's card");
        List<String> row = ec.waitCardRow(requestRow(limit), Duration.ofSeconds(30));
        assertNotNull(row, "The new request (limit " + limit + ") should be listed. Screen: " + ec.describeScreen());
        System.out.println(">>> request row: " + row);
        requested = true;
        assertEquals("REQUESTED", ExpenseCardsPage.cardPill(row), "A new request reads REQUESTED: " + row);
        assertTrue(row.contains("•••• ••••"), "A request has no number yet (\"•••• ••••\"): " + row);
        assertTrue(row.contains("Edit"), "The holder may edit a requested card (\"Edit\"): " + row);
        assertTrue(ec.openCardRow(requestRow(limit)), "The request should open \"Card Details\". Screen: " + ec.describeScreen());
        List<String> detail = ec.screenTextsScrolled(5);
        System.out.println(">>> request detail: " + detail);
        assertTrue(detail.contains("Requested"), "Card Details reads \"Requested\": " + detail);
        assertTrue(detail.contains("PROPOSED LIMIT"), "Card Details shows PROPOSED LIMIT: " + detail);
        assertTrue(detail.contains("JUSTIFICATION") && detail.contains(reason), "Card Details shows JUSTIFICATION \"" + reason + "\": " + detail);
        ec.toolbarBack();
        screenshot("expense-cards-requested");
    }

    @Test
    @Order(6)
    @DisplayName("AEC-05 · user1 edits the request: \"Edit\" → \"Edit Card Details\" (limit pre-filled) → a new limit → \"Re-submit\": the card shows it and still reads REQUESTED (back to the accountant's review)")
    void editRequest() {
        requireDataChanges("edits and re-submits this run's card request");
        assertTrue(requested, "AEC-04 didn't request the card");
        ExpenseCardsPage ec = cards(phone("user1"));
        assertTrue(ec.tapCardRowButton(requestRow(requestLimit()), "Edit"), "The request's \"Edit\" should be tappable. Screen: " + ec.describeScreen());
        assertTrue(ec.sheetOpen(ExpenseCardsPage.EDIT_SHEET, Duration.ofSeconds(8)), "\"Edit Card Details\" should open. Screen: " + ec.describeScreen());
        assertEquals(String.valueOf(requestLimit()), ec.sheetFieldText(0), "The limit is pre-filled. Sheet: " + ec.sheetTexts());
        assertTrue(ec.sheetFieldText(1).contains("e2e Android card request " + run()), "The reason is pre-filled: '" + ec.sheetFieldText(1) + "'");
        assertTrue(ec.setSheetField(0, String.valueOf(editedLimit())), "The limit should take " + editedLimit());
        assertTrue(ec.tapInSheet("Re-submit"), "\"Re-submit\" should be in the sheet");
        assertTrue(ec.waitSheetGone(ExpenseCardsPage.EDIT_SHEET, Duration.ofSeconds(10)),
                "\"Re-submit\" should close the sheet (\"Card updated successfully\"). Sheet: " + ec.sheetTexts());
        List<String> row = ec.waitCardRow(requestRow(editedLimit()), Duration.ofSeconds(30));
        assertNotNull(row, "The request should show the new limit " + editedLimit() + ". Screen: " + ec.describeScreen());
        edited = true;
        forget("openRequests", "limit", requestLimit());
        recordRequest(editedLimit(), "the run's card");
        assertEquals("REQUESTED", ExpenseCardsPage.cardPill(row),
                "A re-submitted request goes back to the accountant's review (REQUESTED; iOS sends \"pending\"): " + row);
    }

    /** The web reviews user1's request (no BS code — user rule); user1's card then reads PENDING. Adds the web's soft findings. */
    private void webReview(Phone p1, int limit, List<String> soft, String label) {
        List<Object> r = web(IOS_KIT, label, WebSteps.from(STEPS, "reviewRequestFor", p1.who().name(), limit));
        Map<String, Object> review = asMap(r.get(0));
        soft.addAll(strings(review.get("soft")));
        System.out.println(">>> web review: " + review.get("said"));
        assertTrue(ok(review), "Web review: " + review.get("said"));
        ExpenseCardsPage ec = cards(p1);
        List<String> pending = ec.waitCardRow(requestRow(limit), Duration.ofSeconds(20));
        assertNotNull(pending, "user1's request should still be listed after the review. Screen: " + ec.describeScreen());
        assertTrue(ExpenseCardsPage.cardPill(pending).startsWith("PENDING"), "After the web review user1's card reads PENDING (a/t): " + pending);
    }

    /**
     * user2: Approval Queue → Cards → user1's pending card (this limit); its texts. As the iOS kits' live checks: the open
     * queue gets 30 s to show it by itself; when it doesn't, {@code soft} gets the finding ("didn't show the new card request
     * live") and the queue is opened again (up to twice) so the chain carries on with the real card. Only a card that never
     * shows fails here (24 Nov: "Cards · 0 pending approval" with the card at PENDING (0/1)).
     */
    private List<String> pendingOnQueue(ExpenseCardsPage q, String holder, int limit, List<String> soft) {
        return pendingOnQueue(q, holder, limit, soft, true);
    }

    /**
     * {@code reopen} false: one 30 s look, no re-opening (parent session, 25 Nov ~01:35: the queue never showing the request
     * is AEC-06's known app finding; re-opening it twice kept both phones idle ~3.5 min before the web fallback).
     */
    private List<String> pendingOnQueue(ExpenseCardsPage q, String holder, int limit, List<String> soft, boolean reopen) {
        q.openQueueTab(ExpenseCardsPage.TAB_CARDS);
        List<String> row = q.waitPendingCardRow(holder, limit, Duration.ofSeconds(30));
        if (row == null && reopen) {
            for (int i = 0; i < 2 && row == null; i++) {
                q = queue(phone("user2"));
                q.openQueueTab(ExpenseCardsPage.TAB_CARDS);
                row = q.waitPendingCardRow(holder, limit, Duration.ofSeconds(15));
            }
            if (row != null) soft.add("FINDING: user2's Approval Queue didn't show " + holder + "'s new card request (" + limit
                    + ".00/mo) live within 30 s; it showed after the queue was opened again");
        }
        assertNotNull(row, holder + "'s request (" + limit + ".00/mo) isn't in user2's Approval Queue → Cards"
                + (reopen ? ", also after opening it again twice" : " within 30 s (the known AEC-06 finding: not re-opened)")
                + " (is user2 still level 1 of user1's department's card levels?). Screen: " + q.describeScreen());
        System.out.println(">>> user2's pending card: " + row);
        if (row.stream().noneMatch(t -> t.equalsIgnoreCase(holder))) {
            System.out.println("!!! the queue row doesn't spell the holder as Settings does ('" + holder + "'); matched on the run's limit");
        }
        assertTrue(row.contains("Reject") && row.contains("Approve"), "user2 should be the next approver (\"Reject\" · \"Approve\"); the row says: " + row);
        return row;
    }

    /** The web's other findings of the case (e.g. the review refusing a request without a BS code), for a FINDING message. */
    private static String also(List<String> soft) {
        return soft.isEmpty() ? "" : ". Also: " + String.join(" · ", soft);
    }

    /** Why user2's queue didn't show the request (AEC-06's app finding), when it didn't. */
    private String queueMiss = "";
    private boolean webOnLevel;

    /** user2's pending row for the run's request, or null when it never shows (the reason is kept in {@link #queueMiss}). */
    private List<String> pendingOrNull(ExpenseCardsPage q, String holder, int limit, List<String> soft) {
        try {
            return pendingOnQueue(q, holder, limit, soft, false);
        } catch (AssertionError e) {
            queueMiss = String.valueOf(e.getMessage());
            return null;
        }
    }

    /**
     * The web login approves / rejects the run's pending request (parent session, 24 Nov: none blocked). It joins card level 1
     * of user1's department beside user2 once ("levelsChanged": the SWEEP puts level 1 back to user2).
     */
    private Map<String, Object> webDecide(Phone p1, int limit, String decision, String reason) {
        if (!webOnLevel) {
            Map<String, Object> lv = asMap(web(IOS_KIT, "card level 1: user2 + the web login (fallback)",
                    WebSteps.from(STEPS, "webLoginOnLevel1", dept, person("user2"))).get(0));
            KitState.patch(KIT, Map.of("levelsChanged", dept));
            webOnLevel = true;
            System.out.println(">>> card level 1 of " + dept + ": user2 + the web login " + lv.get("web") + " → " + lv.get("saved"));
        }
        Map<String, Object> r = asMap(web(IOS_KIT, "the web login " + decision + "s the run's request",
                WebSteps.from(STEPS, "decideCardRequest", p1.who().name(), limit, decision, reason)).get(0));
        System.out.println(">>> web " + decision + ": " + r);
        assertTrue(ok(r), "The web login couldn't " + decision + " the run's request: " + r.get("said") + " (" + r.get("status") + ")");
        return r;
    }

    @Test
    @Order(7)
    @DisplayName("AEC-06 · The web reviews the request (no BS code — user rule) → PENDING; user2 rejects it: Approval Queue → Cards → \"Reject\" → \"Reject Card\" (an empty reason is refused) → the reason: user1 reads REJECTED and \"REJECTION REASON\"")
    void rejectCard() {
        requireDataChanges("the web reviews this run's request; user2 rejects it");
        assertTrue(requested, "AEC-04 didn't request the card");
        int limit = currentLimit();
        Phone p1 = phone("user1");
        String holder = p1.who().name();
        String reason = "e2e Android reject card " + run();
        List<String> soft = new ArrayList<>();
        webReview(p1, limit, soft, "AEC-06 · review");

        ExpenseCardsPage q = queue(phone("user2"));
        boolean viaWeb = pendingOrNull(q, holder, limit, soft) == null;
        if (viaWeb) {
            webDecide(p1, limit, "reject", reason);
        } else {
            assertTrue(q.tapPendingRowButton(holder, limit, "Reject"), "\"Reject\" should be tappable");
            assertTrue(q.sheetOpen(ExpenseCardsPage.REJECT_CARD_SHEET, Duration.ofSeconds(8)), "\"Reject Card\" should open. Screen: " + q.describeScreen());
            assertTrue(q.sheetShowsContaining("Please provide a reason for rejecting this card request from", Duration.ofSeconds(2)),
                    "\"Reject Card\" asks for a reason. Sheet: " + q.sheetTexts());
            assertTrue(q.tapInSheet("Reject"), "The sheet's \"Reject\" should be tappable");
            assertTrue(q.sheetOpen(ExpenseCardsPage.REJECT_CARD_SHEET, Duration.ofSeconds(3)),
                    "An empty reason is refused (\"Reason is required\"): the sheet stays open");
            assertTrue(q.typeHint(ExpenseCardsPage.REJECT_HINT, reason), "The reason field should take the text");
            assertTrue(q.tapInSheet("Reject"), "The sheet's \"Reject\" should be tappable");
            assertTrue(q.waitSheetGone(ExpenseCardsPage.REJECT_CARD_SHEET, Duration.ofSeconds(10)),
                    "\"Reject\" with a reason closes the sheet (\"Card rejected\"). Sheet: " + q.sheetTexts());
            assertTrue(q.waitPendingCardRowGone(holder, limit, Duration.ofSeconds(20)), "The rejected card leaves user2's queue");
        }

        ExpenseCardsPage ec = cards(p1);
        List<String> mine = ec.waitCardRow(requestRow(limit), Duration.ofSeconds(20));
        assertNotNull(mine, "user1's request should still be listed. Screen: " + ec.describeScreen());
        System.out.println(">>> user1 after reject: " + mine);
        cardRejected = true;
        assertEquals("REJECTED", ExpenseCardsPage.cardPill(mine), "user1's card reads REJECTED: " + mine);
        assertTrue(mine.contains("REJECTION REASON") && mine.contains(reason), "user1's card shows \"REJECTION REASON\" \"" + reason + "\": " + mine);
        screenshot("expense-cards-rejected");
        if (viaWeb) fail("FINDING: " + queueMiss + " — so the web login rejected it instead (user1 reads REJECTED) and the chain goes on" + also(soft));
        assertTrue(soft.isEmpty(), "Seen on the web: " + soft);
    }

    @Test
    @Order(8)
    @DisplayName("AEC-07 · user1 re-submits the rejected request (\"Edit\" → \"Re-submit\" → REQUESTED); the web reviews it again; user2 approves it on the phone (\"Approve\"): user1 reads IN-PROGRESS / \"In-Progress\" (iOS ICE-04)")
    void approveCard() {
        requireDataChanges("user1 re-submits the run's request, the web reviews it, user2 approves it (can't be undone)");
        assertTrue(cardRejected, "AEC-06 didn't reject the card");
        int limit = currentLimit();
        Phone p1 = phone("user1");
        String holder = p1.who().name();
        List<String> soft = new ArrayList<>();
        ExpenseCardsPage ec = cards(p1);
        assertTrue(ec.tapCardRowButton(requestRow(limit), "Edit"), "The rejected request's \"Edit\" should be tappable. Screen: " + ec.describeScreen());
        assertTrue(ec.sheetOpen(ExpenseCardsPage.EDIT_SHEET, Duration.ofSeconds(8)), "\"Edit Card Details\" should open. Screen: " + ec.describeScreen());
        assertTrue(ec.tapInSheet("Re-submit"), "\"Re-submit\" should be in the sheet");
        assertTrue(ec.waitSheetGone(ExpenseCardsPage.EDIT_SHEET, Duration.ofSeconds(10)), "\"Re-submit\" closes the sheet. Sheet: " + ec.sheetTexts());
        List<String> again = ec.waitCardRow(requestRow(limit), Duration.ofSeconds(20));
        assertNotNull(again, "The re-submitted request should be listed. Screen: " + ec.describeScreen());
        // 25 Nov 01:2x: read at once after the sheet closed it still said REJECTED; the list may refresh late, so it gets
        // a few seconds and one re-open of the Card tab before that counts.
        String was = ExpenseCardsPage.cardPill(again);
        for (int i = 0; i < 4 && !"REQUESTED".equals(ExpenseCardsPage.cardPill(again)); i++) {
            try {
                Thread.sleep(2_500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (i == 2) ec = cards(p1);
            List<String> now = ec.waitCardRow(requestRow(limit), Duration.ofSeconds(10));
            if (now != null) again = now;
        }
        if (!"REQUESTED".equals(ExpenseCardsPage.cardPill(again))) System.out.println(">>> after Re-submit: " + was + " → " + again);
        assertEquals("REQUESTED", ExpenseCardsPage.cardPill(again), "FINDING? A re-submitted request should go back to the accountant's review "
                + "(REQUESTED); after Re-submit (sheet closed), ~10 s and the Card tab opened again it reads: " + again);
        webReview(p1, limit, soft, "AEC-07 · review again");

        ExpenseCardsPage q = queue(phone("user2"));
        boolean viaWeb = pendingOrNull(q, holder, limit, soft) == null;
        if (viaWeb) {
            webDecide(p1, limit, "approve", "");
        } else {
            assertTrue(q.tapPendingRowButton(holder, limit, "Approve"), "\"Approve\" should be tappable (it approves at once)");
            assertTrue(q.waitPendingCardRowGone(holder, limit, Duration.ofSeconds(20)), "The approved card leaves user2's queue (\"Card approved\")");
        }
        cardApproved = true;
        forget("openRequests", "limit", limit);

        ec = cards(p1);
        List<String> mine = ec.waitCardRow(requestRow(limit), Duration.ofSeconds(20));
        assertNotNull(mine, "user1's approved card should be listed. Screen: " + ec.describeScreen());
        System.out.println(">>> user1 after approve: " + mine);
        assertEquals("IN-PROGRESS", ExpenseCardsPage.cardPill(mine), "An approved card reads IN-PROGRESS until the web activates it: " + mine);
        assertFalse(mine.contains("Edit"), "An approved card can't be edited any more: " + mine);
        assertTrue(ec.openCardRow(requestRow(limit)), "The approved card should open \"Card Details\"");
        List<String> detail = ec.screenTextsScrolled(4);
        assertTrue(detail.contains("In-Progress"), "Card Details reads \"In-Progress\": " + detail);
        ec.toolbarBack();
        if (viaWeb) fail("FINDING (as AEC-06): " + queueMiss + " — so the web login approved it instead (user1 reads IN-PROGRESS) and the chain goes on" + also(soft));
        assertTrue(soft.isEmpty(), "Seen on the web: " + soft);
    }

    @Test
    @Order(9)
    @DisplayName("AEC-08 · user1 requests a second card and deletes it: trash → \"Delete Card?\" (\"⚠ Delete card? This cannot be undone.\") → \"Delete\": it leaves the list (web CE-06's delete)")
    void deleteRequest() {
        requireDataChanges("requests a second card for user1 and deletes it");
        Phone p = phone("user1");
        int limit = deleteLimit();
        ExpenseCardsPage ec = cards(p);
        phoneRequest(ec, limit, "e2e Android card to delete " + run());
        assertTrue(ec.waitSheetGone(ExpenseCardsPage.REQUEST_SHEET, Duration.ofSeconds(10)), "The second request should be sent. Sheet: " + ec.sheetTexts());
        recordRequest(limit, "the request to delete");
        List<String> row = ec.waitCardRow(requestRow(limit), Duration.ofSeconds(30));
        assertNotNull(row, "The second request (limit " + limit + ") should be listed REQUESTED. Screen: " + ec.describeScreen());
        assertTrue(ec.tapCardRowTrash(requestRow(limit)), "The request's trash icon should be tappable. Screen: " + ec.describeScreen());
        assertTrue(ec.sheetOpen(ExpenseCardsPage.DELETE_SHEET, Duration.ofSeconds(8)), "\"Delete Card?\" should open. Screen: " + ec.describeScreen());
        assertTrue(ec.sheetShowsMatching("^⚠ Delete card( ending in \\d{4})?\\? This cannot be undone\\.$"),
                "\"Delete Card?\" warns it can't be undone. Sheet: " + ec.sheetTexts());
        assertTrue(ec.tapInSheet("Delete"), "\"Delete\" should be in the sheet");
        assertTrue(ec.waitSheetGone(ExpenseCardsPage.DELETE_SHEET, Duration.ofSeconds(8)), "\"Delete\" closes the sheet (\"Card deleted\")");
        assertTrue(ec.waitCardRowGone(requestRow(limit), Duration.ofSeconds(25)), "The deleted request leaves the list. Screen: " + ec.describeScreen());
        forget("openRequests", "limit", limit);
    }

    @Test
    @Order(10)
    @DisplayName("AEC-09 · The web activates the run's card as DIGITAL (the BS code should be asked here — user rule): user1 reads \"DIGITAL ACTIVE\" \"•••• <last four>\", Card Details \"Digital Active\" and DIGITAL CARD (iOS ICE-05)")
    void activateCard() {
        requireDataChanges("the web activates the run's card with a test number (kept as user1's card)");
        assertTrue(cardApproved, "AEC-07 didn't approve the card");
        Phone p = phone("user1");
        String holder = p.who().name();
        List<String> soft = new ArrayList<>();
        String number = testCardNumber();
        String last4 = number.substring(12);
        Map<String, Object> act = asMap(web(IOS_KIT, "AEC-09 · activate digital", WebSteps.from(STEPS, "activateCard", holder, number, "digital")).get(0));
        soft.addAll(strings(act.get("soft")));
        System.out.println(">>> web: " + act.get("said"));
        assertTrue(ok(act), "Web activate: " + act.get("said"));
        ExpenseCardsPage ec = cards(p);
        List<String> row = ec.waitCardRow(activeRow(last4), Duration.ofSeconds(25));
        assertNotNull(row, "The run's card •••• " + last4 + " should read active. Screen: " + ec.describeScreen());
        System.out.println(">>> activated: " + row);
        kitLast4 = last4;
        kit("kitCard", last4);
        if (cardCurrency == null) cardCurrency = currencyOf(List.of(row));
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("last4", last4);
        rec.put("type", "digital");
        remember("runCards", rec);
        // 25 Nov: the web reads DIGITAL ACTIVE (it has a digital number and no physical one); Android keys the label on
        // card_type == "digital" and shows ACTIVE. An app finding: noted, and the Card Details checks still run.
        List<String> appFindings = new ArrayList<>();
        if (!"DIGITAL ACTIVE".equals(ExpenseCardsPage.cardPill(row))) {
            appFindings.add("FINDING: user1's row reads " + ExpenseCardsPage.cardPill(row) + ", not \"DIGITAL ACTIVE\" as the web does (row: " + row + ")");
        }
        assertTrue(ec.openCardRow(activeRow(last4)), "The card should open \"Card Details\"");
        List<String> d = ec.screenTextsScrolled(5);
        System.out.println(">>> card details: " + d);
        if (!d.contains("Digital Active")) appFindings.add("FINDING: Card Details doesn't read \"Digital Active\": " + d);
        int i = d.indexOf("DIGITAL CARD");
        assertTrue(i >= 0 && i + 1 < d.size() && d.get(i + 1).endsWith(last4), "CARD NUMBERS shows DIGITAL CARD \"•••• •••• •••• " + last4 + "\": " + d);
        ec.toolbarBack();
        appFindings.addAll(soft);
        assertTrue(appFindings.isEmpty(), String.join(" · ", appFindings));
    }

    @Test
    @Order(11)
    @DisplayName("AEC-25 · Digital first, then physical: the web's \"Assign Physical Card\" gives the run's card a physical number; user1 reads ACTIVE (no longer \"DIGITAL ACTIVE\"), PHYSICAL CARD and the new last four (web CE-46, iOS ICE-06)")
    void physicalAssigned() {
        requireDataChanges("the web assigns a physical number to the run's card");
        String digital = kitCard();
        assertFalse(digital.isEmpty(), "user1 has no active card (AEC-09)");
        Phone p = phone("user1");
        String physical = testCardNumber();
        String p4 = physical.substring(12);
        Map<String, Object> as = asMap(web(IOS_KIT, "AEC-25 · assign the physical card", WebSteps.from(STEPS, "assignPhysical", p.who().name(), digital, physical)).get(0));
        System.out.println(">>> web: " + as.get("said"));
        assertTrue(ok(as), "Web Assign Physical Card: " + as.get("said"));
        ExpenseCardsPage ec = cards(p);
        Predicate<List<String>> mine = r -> ExpenseCardsPage.isActive(r) && (digital.equals(ExpenseCardsPage.last4(r)) || p4.equals(ExpenseCardsPage.last4(r)));
        List<String> row = ec.waitCardRow(mine, Duration.ofSeconds(25));
        assertNotNull(row, "The run's card (•••• " + digital + " / " + p4 + ") should still read active. Screen: " + ec.describeScreen());
        System.out.println(">>> with the physical number: " + row);
        String four = ExpenseCardsPage.last4(row);
        kitLast4 = four;
        kit("kitCard", four);
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("last4", four);
        rec.put("type", "digital, then physical " + p4);
        remember("runCards", rec);
        assertEquals("ACTIVE", ExpenseCardsPage.cardPill(row), "With a physical number the card is no longer \"DIGITAL ACTIVE\": " + row);
        assertEquals(p4, four, "The row shows the new (physical) last four: " + row);
        assertTrue(ec.openCardRow(activeRow(four)), "The card should open \"Card Details\"");
        List<String> d = ec.screenTextsScrolled(5);
        System.out.println(">>> card details: " + d);
        assertTrue(d.contains("Active"), "Card Details reads \"Active\": " + d);
        int j = d.indexOf("PHYSICAL CARD");
        assertTrue(j >= 0 && j + 1 < d.size() && d.get(j + 1).endsWith(p4), "CARD NUMBERS shows PHYSICAL CARD \"•••• •••• •••• " + p4 + "\": " + d);
        ec.toolbarBack();
    }

    @Test
    @Order(12)
    @DisplayName("AEC-26 · The web suspends the run's card: user1 reads SUSPENDED (no Edit), Card Details \"Suspended\" with \"📜 History\"; without another active card no \"⬆\" upload and no \"＋  Request top up\"")
    void suspendedCard() {
        requireDataChanges("the web suspends the run's card (AEC-28 reactivates it)");
        String last4 = kitCard();
        assertFalse(last4.isEmpty(), "user1 has no active card (AEC-09)");
        Phone p = phone("user1");
        Map<String, Object> s = asMap(web(IOS_KIT, "AEC-26 · suspend", WebSteps.from(STEPS, "suspendCard", p.who().name(), last4)).get(0));
        System.out.println(">>> web: " + s.get("said"));
        assertTrue(ok(s), "Web suspend: " + s.get("said"));
        kit("suspendedRunCard", last4);

        ExpenseCardsPage ec = cards(p);
        List<String> row = ec.waitCardRow(r -> last4.equals(ExpenseCardsPage.last4(r)) && "SUSPENDED".equals(ExpenseCardsPage.cardPill(r)), Duration.ofSeconds(25));
        assertNotNull(row, "The card •••• " + last4 + " should read SUSPENDED. Screen: " + ec.describeScreen());
        assertFalse(row.contains("Edit"), "A suspended card offers the holder no Edit: " + row);
        boolean otherActive = ec.allCardRows().stream().anyMatch(r -> ExpenseCardsPage.isActive(r) && !last4.equals(ExpenseCardsPage.last4(r)));
        assertTrue(ec.openCardRow(cardRowOf(last4)), "The suspended card still opens \"Card Details\"");
        assertTrue(ec.hasText("Suspended", Duration.ofSeconds(4)), "Card Details reads \"Suspended\". Screen: " + ec.describeScreen());
        String history = ec.openCardHistory();
        assertTrue(history.startsWith("Card History"), "\"📜 History\" still opens. Screen: " + ec.describeScreen());
        ec.closeSheet(history);
        ec.toolbarBack();

        ExpenseCardsPage rc = receipts(p);
        boolean fab = rc.uploadFabShown(Duration.ofSeconds(4));
        ExpenseCardsPage ex = extension(p);
        boolean topUp = ex.topUpFabShown(Duration.ofSeconds(3));
        System.out.println(">>> while suspended: other active card " + otherActive + " · ⬆ " + fab + " · Request top up " + topUp);
        if (otherActive) {
            System.out.println(">>> user1 holds another active card: uploads and top-ups stay offered on it");
        } else {
            assertFalse(fab, "Without an active card My Transactions offers no \"⬆\" (the holder can still read the receipts)");
            assertFalse(topUp, "Without an active card Card Extension offers no \"＋  Request top up\"");
        }
    }

    @Test
    @Order(13)
    @DisplayName("AEC-27 · The web accountant requests a card for user1 (no BS code — user rule): it appears on user1's Card tab with its JUSTIFICATION; the web reviews it if needed, user2 approves it on the phone, the web activates it as PHYSICAL straight away: user1 reads ACTIVE and PHYSICAL CARD with its last four (iOS ICE-34/35); then the web suspends it (one live card)")
    void accountantRequest() {
        requireDataChanges("the web requests a card for user1, user2 approves it, the web activates it as physical and suspends it (kept)");
        Phone p = phone("user1");
        String holder = p.who().name();
        int limit = accountantLimit();
        String why = "e2e Android accountant request " + run();
        List<String> soft = new ArrayList<>();
        // A web request an earlier run left open blocks "Request New Card" for the holder ("a holder with a live card or
        // request is blocked"; 25 Nov: run 7's €607). Only its requester (the web login) may delete it, so it goes here.
        for (Map<String, Object> e : kitList("openRequests")) {
            if (!"the web's request".equals(e.get("what")) || !(e.get("limit") instanceof Number lim)) continue;
            if (e.get("run") instanceof Number n && n.intValue() == run()) continue;
            Map<String, Object> d = asMap(web(IOS_KIT, "AEC-27 · delete an earlier run's web request",
                    WebSteps.from(STEPS, "deleteWebRequest", holder, lim.intValue())).get(0));
            System.out.println(">>> web: " + d.get("said"));
            if (ok(d)) forget("openRequests", "limit", lim);
        }
        Map<String, Object> r = asMap(web(IOS_KIT, "AEC-27 · request a card for user1",
                WebSteps.from(STEPS, "requestCardFor", holder, limit, why, currency())).get(0));
        soft.addAll(strings(r.get("soft")));
        System.out.println(">>> web: " + r.get("said"));
        assertTrue(ok(r), "Web Request New Card for " + holder + ": " + r.get("said"));
        recordRequest(limit, "the web's request");

        ExpenseCardsPage ec = cards(p);
        List<String> row = ec.waitCardRow(requestRow(limit), Duration.ofSeconds(30));
        assertNotNull(row, "The card the web requested (limit " + limit + ") should be on user1's Card tab. Screen: " + ec.describeScreen());
        System.out.println(">>> the web's request on the phone: " + row);
        String pill = ExpenseCardsPage.cardPill(row);
        assertTrue(pill.matches("REQUESTED|PENDING \\(\\d+/\\d+\\)"), "It reads REQUESTED or PENDING: " + row);
        assertTrue(ec.openCardRow(requestRow(limit)), "It should open \"Card Details\"");
        List<String> d = ec.screenTextsScrolled(5);
        assertTrue(d.contains(why), "Card Details shows the accountant's JUSTIFICATION \"" + why + "\": " + d);
        ec.toolbarBack();
        if (pill.equals("REQUESTED")) webReview(p, limit, soft, "AEC-27 · review the web's request");

        ExpenseCardsPage q = queue(phone("user2"));
        // The known AEC-06 finding (the request never reaches user2's queue): one 30 s look, then the web login approves.
        boolean viaWeb = pendingOrNull(q, holder, limit, soft) == null;
        if (viaWeb) {
            webDecide(p, limit, "approve", "");
        } else {
            assertTrue(q.tapPendingRowButton(holder, limit, "Approve"), "\"Approve\" should be tappable");
            assertTrue(q.waitPendingCardRowGone(holder, limit, Duration.ofSeconds(20)), "The approved card leaves user2's queue (\"Card approved\")");
        }
        forget("openRequests", "limit", limit);

        String number = testCardNumber();
        String last4 = number.substring(12);
        Map<String, Object> act = asMap(web(IOS_KIT, "AEC-27 · activate as physical", WebSteps.from(STEPS, "activateCard", holder, number, "physical")).get(0));
        soft.addAll(strings(act.get("soft")));
        System.out.println(">>> web: " + act.get("said"));
        assertTrue(ok(act), "Web activate (physical): " + act.get("said"));
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("last4", last4);
        rec.put("type", "physical (the web's request)");
        remember("runCards", rec);
        kit("webCardActive", last4);

        ec = cards(p);
        List<String> active = ec.waitCardRow(activeRow(last4), Duration.ofSeconds(25));
        assertNotNull(active, "The web's card •••• " + last4 + " should read active. Screen: " + ec.describeScreen());
        System.out.println(">>> activated as physical: " + active);
        assertEquals("ACTIVE", ExpenseCardsPage.cardPill(active), "A card activated as physical reads ACTIVE (not \"DIGITAL ACTIVE\"): " + active);
        assertTrue(ec.openCardRow(activeRow(last4)), "The card should open \"Card Details\"");
        List<String> d2 = ec.screenTextsScrolled(5);
        System.out.println(">>> card details: " + d2);
        int i = d2.indexOf("PHYSICAL CARD");
        assertTrue(i >= 0 && i + 1 < d2.size() && d2.get(i + 1).endsWith(last4), "CARD NUMBERS shows PHYSICAL CARD \"•••• •••• •••• " + last4 + "\": " + d2);
        assertFalse(d2.contains("DIGITAL CARD"), "A card activated as physical has no DIGITAL CARD: " + d2);
        ec.toolbarBack();

        // One live card per holder (iOS rule): the web suspends this one; it stays suspended. AEC-28 reactivates the run's card.
        Map<String, Object> s = asMap(web(IOS_KIT, "AEC-27 · suspend the web's card", WebSteps.from(STEPS, "suspendCard", holder, last4)).get(0));
        System.out.println(">>> web: " + s.get("said"));
        assertTrue(ok(s), "Web suspend of the web's card: " + s.get("said"));
        kit("webCardActive", null);
        Map<String, Object> sus = new LinkedHashMap<>();
        sus.put("last4", last4);
        sus.put("text", "the web's request, activated as physical");
        remember("suspendedCards", sus);
        if (viaWeb) fail("FINDING (as AEC-06): " + queueMiss + " — so the web login approved it instead and the chain goes on" + also(soft));
        assertTrue(soft.isEmpty(), "Seen on the web: " + soft);
    }

    @Test
    @Order(14)
    @DisplayName("AEC-28 · The web reactivates the run's card (web CE-07): user1 reads it active again and \"⬆\" is back")
    void reactivatedCard() {
        requireDataChanges("the web reactivates the run's card");
        String last4 = kitCard();
        Phone p = phone("user1");
        Map<String, Object> r = asMap(web(IOS_KIT, "AEC-28 · reactivate", WebSteps.from(STEPS, "reactivateCard", p.who().name(), last4)).get(0));
        System.out.println(">>> web: " + r.get("said"));
        assertTrue(ok(r), "Web reactivate: " + r.get("said"));
        kit("suspendedRunCard", null);
        ExpenseCardsPage ec = cards(p);
        assertNotNull(ec.waitCardRow(activeRow(last4), Duration.ofSeconds(25)), "The card •••• " + last4 + " reads active again. Screen: " + ec.describeScreen());
        ExpenseCardsPage rc = receipts(p);
        assertTrue(rc.uploadFabShown(Duration.ofSeconds(8)), "With the card active again My Transactions offers \"⬆\"");
    }

    @Test
    @Order(15)
    @DisplayName("AEC-29 · The request cap (web Settings, for the run, then put back): a flat cap of 100, then a weekly-salary cap (the stored multiplier, 100 without a deal) — user1's request far above it should be refused with its message")
    void requestCap() {
        requireDataChanges("sets the card request cap on the web for the run (put back as recorded); user1 deletes what the phone sends");
        Phone p = phone("user1");
        List<String> soft = new ArrayList<>();
        Map<String, Object> before = asMap(web(IOS_KIT, "AEC-29 · read the request cap", WebSteps.from(STEPS, "requestCapOf")).get(0));
        kit("capBefore", new LinkedHashMap<>(before));
        System.out.println(">>> request cap before: " + before);
        try {
            int n = 0;
            for (String basis : List.of("max_amount", "weekly_salary")) {
                Map<String, Object> want = new LinkedHashMap<>();
                want.put("enabled", true);
                want.put("basis", basis);
                want.put("max_amount", 100);
                want.put("salary_multiplier", null);
                Map<String, Object> set = asMap(web(IOS_KIT, "AEC-29 · cap " + basis, WebSteps.from(STEPS, "setRequestCap", want)).get(0));
                System.out.println(">>> cap " + basis + ": " + set.get("said") + " → " + set.get("after"));
                Map<String, Object> after = asMap(set.get("after"));
                assertTrue(Boolean.TRUE.equals(after.get("enabled")) && basis.equals(after.get("basis")), "The web didn't store the " + basis + " cap: " + set);
                int limit = 90000 + n * 1000 + run() % 100;
                n++;
                ExpenseCardsPage ec = cards(p);
                phoneRequest(ec, limit, "e2e Android over the " + basis + " cap " + run());
                if (ec.sheetOpen(ExpenseCardsPage.REQUEST_SHEET, Duration.ofSeconds(3))) {
                    System.out.println(">>> the phone refused " + limit + " (" + basis + "): " + ec.sheetTexts());
                    ec.tapInSheet("Cancel");
                    continue;
                }
                recordRequest(limit, "over the " + basis + " cap");
                List<String> row = ec.waitCardRow(requestRow(limit), Duration.ofSeconds(20));
                soft.add("the phone sent a request of " + limit + " over the " + basis + " cap with no message"
                        + (row == null ? " (not listed afterwards)" : ": " + row)
                        + " — Android's request form doesn't apply the cap (CardUserCardsFragment.kt:2510-2523)");
                if (row != null) {
                    assertTrue(phoneDelete(cards(p), requestRow(limit)), "user1 should delete the over-cap request. Screen: " + ec.describeScreen());
                }
                forget("openRequests", "limit", limit);
            }
        } finally {
            Map<String, Object> back = asMap(web(IOS_KIT, "AEC-29 · put the cap back", WebSteps.from(STEPS, "setRequestCap", before)).get(0));
            System.out.println(">>> cap put back: " + back.get("said") + " → " + back.get("after"));
            kit("capBefore", null);
        }
        assertTrue(soft.isEmpty(), "Seen on the phone: " + soft);
    }

    // ================================================================ receipts

    @Test
    @Order(40)
    @DisplayName("AEC-10 · Upload checks, nothing sent: \"⬆\" → \"Upload Receipts\" (\"Receipt 1\", \"Tap to select receipt image or PDF\", \"Currency: …\"); \"Submit 1 Receipt\" greyed out; future days disabled; no file → refused; 9999 → \"This upload (…) exceeds the card's available limit …\"")
    void uploadChecks() {
        Phone p = phone("user1");
        String last4 = kitCard();
        requireRole(!last4.isEmpty(), "user1 has no active card (the upload button \"⬆\" needs one)");
        ExpenseCardsPage ec = receipts(p);
        int before = ec.receiptCount();
        requireRole(ec.uploadFabShown(Duration.ofSeconds(10)), "user1's My Transactions has no \"⬆\" (needs an active card)");
        assertTrue(ec.openUploadSheet(), "\"⬆\" should open \"Upload Receipts\". Screen: " + ec.describeScreen());
        assertTrue(ec.chooseUploadCard(last4), "The upload should go on •••• " + last4 + ". Sheet: " + ec.sheetTexts());
        assertTrue(ec.sheetShows("Receipt 1"), "The sheet starts with \"Receipt 1\". Sheet: " + ec.sheetTexts());
        assertTrue(ec.sheetShows(ExpenseCardsPage.PICK_FILE), "The file area reads \"" + ExpenseCardsPage.PICK_FILE + "\"");
        String cur = ec.uploadCurrency();
        assertFalse(cur.isEmpty(), "The block shows \"Currency: <the card's currency>\". Sheet: " + ec.sheetTexts());
        cardCurrency = cur;
        assertEquals(Boolean.FALSE, ec.submitEnabled(1), "\"Submit 1 Receipt\" is greyed out until an amount is typed");
        assertTrue(ec.openDatePicker(), "The date field opens the date picker. Screen: " + ec.describeScreen());
        Boolean tomorrow = ec.dayEnabled(LocalDate.now().plusDays(1));
        System.out.println(">>> tomorrow pickable: " + tomorrow);
        if (tomorrow != null) assertFalse(tomorrow, "Future days are disabled in the date picker (maxDate = today)");
        assertTrue(ec.confirmDatePicker(), "OK keeps today");
        String check = "e2e Android check " + System.currentTimeMillis() % 100000;
        assertTrue(ec.typeHint(ExpenseCardsPage.VENDOR_HINT, check), "Vendor should take text");
        assertTrue(ec.typeHint(ExpenseCardsPage.AMOUNT_HINT, "1.00"), "Amount should take 1.00");
        assertEquals(Boolean.TRUE, ec.submitEnabled(1), "With an amount \"Submit 1 Receipt\" is enabled");
        assertTrue(ec.tapSubmit(1), "\"Submit 1 Receipt\" should be tappable");
        assertTrue(ec.sheetOpen(ExpenseCardsPage.UPLOAD_SHEET, Duration.ofSeconds(3)),
                "Without a file the upload is refused (\"Receipt 1: attach a receipt file\"): the sheet stays open");
        assertTrue(ec.retype("1.00", "9999"), "The amount should take 9999");
        assertTrue(ec.limitErrorShown(Duration.ofSeconds(4)), "9999 is more than the card allows: the limit error shows. Sheet: " + ec.sheetTexts());
        System.out.println(">>> limit error: " + ec.limitErrorText());
        assertEquals(Boolean.FALSE, ec.submitEnabled(1), "Over the limit \"Submit 1 Receipt\" is greyed out");
        assertTrue(ec.closeSheet(ExpenseCardsPage.UPLOAD_SHEET), "Back closes \"Upload Receipts\"");
        ec = receipts(p);
        assertEquals(before, ec.receiptCount(), "Nothing was sent: the receipt count is unchanged");
        assertFalse(ec.hasText(check, Duration.ofSeconds(2)), "No \"" + check + "\" receipt was made");
    }

    @Test
    @Order(41)
    @DisplayName("AEC-11 · user1 uploads three receipts in one batch (Harrow Lane 18.25 with \"Request top-up\", Greenfield Market 13.00, Weavers Bakery 13.50; Image Gallery, this run's days) → \"Submit 3 Receipts\": all \"Unreconciled\"; Harrow shows \"Top-Up\"")
    void uploadReceipts() {
        requireDataChanges("uploads three receipts on user1's card");
        Phone p = phone("user1");
        String last4 = kitCard();
        assertFalse(last4.isEmpty(), "user1 has no active card (AEC-09)");
        pushReceiptImages(p);
        RECEIPTS.forEach(this::day);
        ExpenseCardsPage ec = receipts(p);
        assertTrue(ec.uploadFabShown(Duration.ofSeconds(10)), "\"⬆\" should show with an active card. Screen: " + ec.describeScreen());
        assertTrue(ec.openUploadSheet(), "\"⬆\" should open \"Upload Receipts\". Screen: " + ec.describeScreen());
        assertTrue(ec.chooseUploadCard(last4), "The upload should go on •••• " + last4 + ". Sheet: " + ec.sheetTexts());
        String cur = ec.uploadCurrency();
        if (!cur.isEmpty()) cardCurrency = cur;
        for (int i = 0; i < RECEIPTS.size(); i++) {
            Receipt r = RECEIPTS.get(i);
            String n = "Receipt " + (i + 1) + " (" + r.shop() + ")";
            if (i > 0) assertTrue(ec.addAnotherReceipt(), "\"+ Add Another Receipt\" should add " + n);
            fillBlock(ec, p, r, n);
            if (r == HARROW) assertTrue(ec.tickInSheet("Request top-up"), n + ": \"Request top-up\" should tick. Sheet: " + ec.sheetTexts());
        }
        System.out.println(">>> picked files: " + ec.pickedFileNames());
        assertTrue(ec.tapSubmit(RECEIPTS.size()), "\"Submit 3 Receipts\" should be tappable. Sheet: " + ec.sheetTexts());
        assertTrue(ec.waitSheetGone(ExpenseCardsPage.UPLOAD_SHEET, Duration.ofSeconds(150)),
                "The files go to S3 and the batch is sent: the sheet closes (\"Receipts submitted successfully\"). Sheet: " + ec.sheetTexts());
        RECEIPTS.forEach(this::recordReceipt);
        ec = receipts(p);
        List<String> pills = new ArrayList<>();
        List<String> harrow = null;
        for (Receipt r : RECEIPTS) {
            List<String> row = ec.waitReceiptRow(vendor(r), Duration.ofSeconds(20));
            assertNotNull(row, "My Transactions should list \"" + vendor(r) + "\". Screen: " + ec.describeScreen());
            System.out.println(">>> " + r.key() + ": " + row);
            pills.add(ExpenseCardsPage.receiptPill(row));
            if (r == HARROW) harrow = row;
        }
        uploaded = true;
        assertEquals(List.of("Unreconciled", "Unreconciled", "Unreconciled"), pills, "Uploads read \"Unreconciled\" until a statement line matches them");
        assertTrue(harrow.contains("Top-Up"), "Harrow Lane, uploaded with \"Request top-up\", shows \"Top-Up\": " + harrow);
        screenshot("expense-cards-uploaded");
    }

    @Test
    @Order(42)
    @DisplayName("AEC-12 · Harrow Lane's \"Receipt Details\" (user1): Vendor, Amount 18.25, Card No \"•••• <last four>\"; \"Edit\", \"Delete\", \"History\" (→ \"History\" sheet); \"Edit Receipt\" with no amount → \"Save Changes\" refused; nothing saved")
    void receiptDetail() {
        assertTrue(uploaded, "AEC-11 didn't upload the receipts");
        Phone p = phone("user1");
        String last4 = kitCard();
        ExpenseCardsPage ec = receipts(p);
        ec.setSearch(HARROW.amount());
        assertTrue(ec.openReceipt(vendor(HARROW)), "Harrow Lane's row should open \"Receipt Details\". Screen: " + ec.describeScreen());
        assertTrue(ec.sheetShows("Vendor") && ec.sheetShows(vendor(HARROW)), "Receipt Details shows Vendor \"" + vendor(HARROW) + "\". Sheet: " + ec.sheetTexts());
        assertTrue(ec.sheetShows("Amount") && ec.sheetShowsContaining(HARROW.amount(), Duration.ofSeconds(2)), "Receipt Details shows Amount "
                + HARROW.amount() + ". Sheet: " + ec.sheetTexts());
        assertTrue(ec.sheetShows("Card No"), "Receipt Details shows \"Card No\"");
        assertTrue(ec.sheetShows("•••• " + last4, Duration.ofSeconds(10)), "Card No reads \"•••• " + last4 + "\". Sheet: " + ec.sheetTexts());
        for (String b : List.of("Edit", "Delete", "History")) {
            assertTrue(ec.sheetHasButton(b), "An unapproved receipt offers \"" + b + "\". Sheet: " + ec.sheetTexts());
        }
        System.out.println(">>> Query offered: " + ec.sheetHasButton("Query"));
        assertTrue(ec.tapInSheet("History"), "\"History\" should be tappable");
        assertTrue(ec.sheetShows("Receipt", Duration.ofSeconds(8)), "The \"History\" sheet names the receipt. Sheet: " + ec.sheetTexts());
        ec.waitTextGone("Loading history...", Duration.ofSeconds(15));
        System.out.println(">>> receipt history: " + ec.sheetTexts());
        assertEquals(vendor(HARROW), ec.sheetValueAfter("Receipt"), "The \"History\" sheet is Harrow Lane's");
        ec.back();
        assertTrue(ec.sheetOpen(ExpenseCardsPage.RECEIPT_DETAILS, Duration.ofSeconds(5)), "Back returns to \"Receipt Details\"");
        assertTrue(ec.tapInSheet("Edit"), "\"Edit\" should be tappable");
        assertTrue(ec.sheetOpen(ExpenseCardsPage.EDIT_RECEIPT, Duration.ofSeconds(8)), "\"Edit Receipt\" should open. Screen: " + ec.describeScreen());
        assertTrue(ec.clearAmountAndSave("Save Changes"), "AMOUNT should clear and \"Save Changes\" be tappable");
        assertTrue(ec.sheetOpen(ExpenseCardsPage.EDIT_RECEIPT, Duration.ofSeconds(3)),
                "Without an amount the save is refused (\"Amount is required\"): the sheet stays open");
        assertTrue(ec.tapInSheet("Cancel"), "\"Cancel\" should be in the sheet");
        assertTrue(ec.waitSheetGone(ExpenseCardsPage.EDIT_RECEIPT, Duration.ofSeconds(6)), "Cancel closes \"Edit Receipt\"");
        ec = receipts(p);
        ec.setSearch(HARROW.amount());
        List<String> row = ec.waitReceiptRow(vendor(HARROW), Duration.ofSeconds(10));
        assertNotNull(row, "Harrow Lane is still listed");
        assertTrue(row.stream().anyMatch(t -> t.endsWith(HARROW.amount())), "Nothing was saved: Harrow Lane still reads " + HARROW.amount() + ": " + row);
    }

    @Test
    @Order(43)
    @DisplayName("AEC-13 · user1 deletes Weavers Bakery (not yet matched): trash → \"Delete Receipt?\" (\"Are you sure you want to delete the receipt for …? This action cannot be undone.\") → \"Delete\": the row leaves the list")
    void deleteReceipt() {
        requireDataChanges("deletes this run's Weavers Bakery receipt");
        assertTrue(uploaded, "AEC-11 didn't upload the receipts");
        ExpenseCardsPage ec = receipts(phone("user1"));
        ec.setSearch(WEAVERS.amount());
        assertTrue(ec.tapReceiptTrash(vendor(WEAVERS)), "Weavers Bakery's trash should open \"Delete Receipt?\". Screen: " + ec.describeScreen());
        String msg = ec.dialogMessage();
        assertTrue(msg.contains(vendor(WEAVERS)) && msg.contains("This action cannot be undone"), "\"Delete Receipt?\" names the receipt and warns: '" + msg + "'");
        assertTrue(ec.tapDialogButton("Delete"), "\"Delete\" should be in the dialog");
        assertTrue(ec.waitReceiptRowGone(vendor(WEAVERS), Duration.ofSeconds(20)), "Weavers Bakery leaves My Transactions (\"Receipt deleted\")");
        forget("openReceipts", "vendor", vendor(WEAVERS));
    }

    @Test
    @Order(44)
    @DisplayName("AEC-14 · The web imports a statement (this run's days: Harrow Lane, Greenfield, Northgate), sends the Northgate line to user1 (\"Submit 1 to Crew Portals\") and matches Harrow Lane and Greenfield; user2 approves Harrow and rejects Greenfield with a reason: user1 reads \"Approved\" and \"Rejected\"")
    void approveAndRejectReceipts() {
        requireDataChanges("the web imports a statement and matches two receipts; user2 approves one and rejects the other");
        assertTrue(uploaded, "AEC-11 didn't upload the receipts");
        String last4 = kitCard();
        assertFalse(last4.isEmpty(), "user1 has no active card (AEC-09)");
        List<Object> lines = new ArrayList<>(List.of(line(HARROW, last4), line(GREENFIELD, last4), line(NORTHGATE, last4)));
        List<Object> w = web(IOS_KIT, "AEC-14 · statement and match",
                WebSteps.from(STEPS, "importStatementAndroid", statementDir(), run(), lines, currency()),
                WebSteps.from(STEPS, "submitToCrewPortals", run(), List.of(NORTHGATE.shop())),
                step("matchReceipt", vendor(HARROW), HARROW.total()),
                step("matchReceipt", vendor(GREENFIELD), GREENFIELD.total()),
                step("inApprovalQueue", vendor(HARROW)),
                step("inApprovalQueue", vendor(GREENFIELD)));
        String banner = String.valueOf(asMap(w.get(0)).get("banner"));
        Map<String, Object> crew = asMap(w.get(1));
        northgateSent = ok(crew);
        northgateSaid = String.valueOf(crew.get("said"));
        String webSaid = "import \"" + banner + "\", crew portal \"" + northgateSaid + "\", match Harrow " + asMap(w.get(2)).get("said")
                + ", Greenfield " + asMap(w.get(3)).get("said") + ", web queue Harrow " + w.get(4) + " / Greenfield " + w.get(5);
        System.out.println(">>> web: " + webSaid);
        assertTrue(banner.matches("(?is).*imported successfully.*"), "The statement import: " + banner);
        assertFalse(banner.matches("(?is)^0 transactions?.*"), "The statement imported nothing (\"" + banner + "\") (this run's days: " + days + ")");
        statementImported = true;

        ExpenseCardsPage q = queue(phone("user2"));
        q.openQueueTab(ExpenseCardsPage.TAB_RECEIPTS);
        assertTrue(q.openQueueReceipt(merchantRegex(HARROW), Duration.ofSeconds(30)), "Harrow Lane isn't in user2's Receipts / Transactions (web: "
                + webSaid + "). Screen: " + q.describeScreen());
        System.out.println(">>> user2's Harrow Lane: " + q.sheetTexts());
        assertTrue(q.sheetHasButton("Approve"), "user2 should be the next approver (\"Approve\" in Receipt Details). Sheet: " + q.sheetTexts());
        assertTrue(q.tapInSheet("Approve"), "\"Approve\" should be tappable");
        assertTrue(q.waitSheetGone(ExpenseCardsPage.RECEIPT_DETAILS, Duration.ofSeconds(10)), "\"Approve\" closes the sheet (\"Approved\")");
        assertTrue(q.waitQueueReceiptGone(merchantRegex(HARROW), Duration.ofSeconds(20)), "Harrow Lane leaves user2's queue");
        approved = true;
        assertTrue(q.openQueueReceipt(merchantRegex(GREENFIELD), Duration.ofSeconds(30)), "Greenfield isn't in user2's Receipts / Transactions (web: "
                + webSaid + "). Screen: " + q.describeScreen());
        assertTrue(q.tapInSheet("Reject"), "\"Reject\" should be in Receipt Details. Sheet: " + q.sheetTexts());
        assertTrue(q.sheetOpen(ExpenseCardsPage.REJECT_RECEIPT_SHEET, Duration.ofSeconds(8)), "\"Reject Receipt\" should open. Screen: " + q.describeScreen());
        assertTrue(q.tapInSheet("Reject"), "The sheet's \"Reject\" should be tappable");
        assertTrue(q.sheetOpen(ExpenseCardsPage.REJECT_RECEIPT_SHEET, Duration.ofSeconds(3)), "An empty reason is refused (\"Reason is required\"): the sheet stays open");
        assertTrue(q.typeHint(ExpenseCardsPage.REJECT_HINT, "e2e Android reject receipt " + run()), "The reason field should take the text");
        assertTrue(q.tapInSheet("Reject"), "The sheet's \"Reject\" should be tappable");
        assertTrue(q.waitSheetGone(ExpenseCardsPage.REJECT_RECEIPT_SHEET, Duration.ofSeconds(10)), "\"Reject\" with a reason closes the sheet (\"Rejected\")");
        receiptRejected = true;

        ExpenseCardsPage ec = receipts(phone("user1"));
        ec.setSearch(HARROW.amount());
        List<String> h = ec.waitReceiptRow(vendor(HARROW), Duration.ofSeconds(15));
        assertNotNull(h, "Harrow Lane should be on user1's list. Screen: " + ec.describeScreen());
        assertEquals("Approved", ExpenseCardsPage.receiptPill(h), "user1's Harrow Lane reads \"Approved\": " + h);
        assertFalse(ec.receiptHasTrash(vendor(HARROW)), "An approved receipt can't be deleted (no trash)");
        ec.setSearch(GREENFIELD.amount());
        List<String> g = ec.waitReceiptRow(vendor(GREENFIELD), Duration.ofSeconds(15));
        assertNotNull(g, "Greenfield should be on user1's list. Screen: " + ec.describeScreen());
        assertEquals("Rejected", ExpenseCardsPage.receiptPill(g), "user1's Greenfield reads \"Rejected\": " + g);
        screenshot("expense-cards-approved-rejected");
    }

    @Test
    @Order(45)
    @DisplayName("AEC-15 · user1 resubmits Greenfield: the Rejected row → \"Edit & Resubmit Receipt\" (\"Edit and resubmit this receipt\") → \"Save & Resubmit\": no longer Rejected")
    void resubmitReceipt() {
        requireDataChanges("resubmits this run's rejected Greenfield receipt");
        assertTrue(receiptRejected, "AEC-14 didn't reject Greenfield");
        Phone p = phone("user1");
        ExpenseCardsPage ec = receipts(p);
        ec.setSearch(GREENFIELD.amount());
        assertTrue(ec.openReceipt(vendor(GREENFIELD)), "Greenfield's row should open. Screen: " + ec.describeScreen());
        assertTrue(ec.sheetOpen(ExpenseCardsPage.EDIT_RESUBMIT, Duration.ofSeconds(5)), "A rejected receipt opens \"Edit & Resubmit Receipt\" directly. Sheet: "
                + ec.sheetTexts());
        assertTrue(ec.sheetShowsContaining("Edit and resubmit this receipt", Duration.ofSeconds(2)), "The sheet says \"Edit and resubmit this receipt\"");
        if (ec.sheetTexts().stream().noneMatch(t -> t.contains("e2e Android reject receipt"))) {
            System.out.println("!!! FINDING: Android's \"Edit & Resubmit Receipt\" shows no rejection reason or rejector (web shows both)");
        }
        assertTrue(ec.tapSheetContentButton("Save & Resubmit"), "\"Save & Resubmit\" should be tappable");
        assertTrue(ec.waitSheetGone(ExpenseCardsPage.EDIT_RESUBMIT, Duration.ofSeconds(30)), "\"Save & Resubmit\" closes the sheet (\"Receipt resubmitted\"). Sheet: "
                + ec.sheetTexts());
        ec = receipts(p);
        ec.setSearch(GREENFIELD.amount());
        List<String> g = ec.waitReceiptRow(vendor(GREENFIELD), Duration.ofSeconds(15));
        assertNotNull(g, "Greenfield should still be listed. Screen: " + ec.describeScreen());
        String pill = ExpenseCardsPage.receiptPill(g);
        System.out.println(">>> Greenfield after resubmit: " + pill + " " + g);
        if (pill.equals("Pending Code")) System.out.println("!!! FINDING (as on web CE-13): the resubmitted receipt reads \"Pending Code\" instead of going back to approval");
        assertNotEquals("Rejected", pill, "After \"Save & Resubmit\" Greenfield is no longer Rejected: " + g);
    }

    @Test
    @Order(46)
    @DisplayName("AEC-16 · The web posts Harrow Lane (Process Card Expenses → 12-001 → Post): user1's row reads \"Posted\" (no trash); the card's AVAILABLE drops by 18.25")
    void postedReceipt() {
        requireDataChanges("the web posts this run's Harrow Lane receipt");
        assertTrue(approved, "AEC-14 didn't approve Harrow Lane");
        Phone p = phone("user1");
        String last4 = kitCard();
        double before = available(p, last4);
        Map<String, Object> post = asMap(web(IOS_KIT, "AEC-16 · post", step("postReceipt", vendor(HARROW), HARROW.total())).get(0));
        assertTrue(ok(post), "Web post: " + post.get("said"));
        posted = true;
        ExpenseCardsPage ec = receipts(p);
        ec.setSearch(HARROW.amount());
        List<String> h = ec.waitReceiptRow(vendor(HARROW), Duration.ofSeconds(15));
        assertNotNull(h, "Harrow Lane should be on user1's list. Screen: " + ec.describeScreen());
        assertEquals("Posted", ExpenseCardsPage.receiptPill(h), "user1's Harrow Lane reads \"Posted\": " + h);
        assertFalse(ec.receiptHasTrash(vendor(HARROW)), "A posted receipt can't be deleted (no trash)");
        forget("openReceipts", "vendor", vendor(HARROW));
        double after = available(p, last4);
        assertEquals(HARROW.total(), round2(before - after), 0.001, "The card's AVAILABLE drops by " + HARROW.amount() + " (" + before + " → " + after + ")");
    }

    @Test
    @Order(47)
    @DisplayName("AEC-17 · The statement line sent to user1 (web \"Submit 1 to Crew Portals\", CE-31/32): Northgate Pharmacy with \"Upload Receipt\" → \"Edit Receipt\" → \"📁  Upload Receipt\" (Image Gallery) + \"Northgate Pharmacy · e2e Android <run>\" → \"Save Changes\": the receipt is attached (kept, with its line)")
    void attachToStatementLine() {
        requireDataChanges("attaches user1's receipt to the statement line the web sent them (kept with its line)");
        assertTrue(statementImported, "AEC-14 didn't import the statement");
        assertTrue(northgateSent, "The web didn't send the Northgate line to user1's portal (AEC-14: " + northgateSaid + ")");
        Phone p = phone("user1");
        pushReceiptImages(p);
        String rx = merchantRegex(NORTHGATE);
        List<String> row = receiptRow(p, NORTHGATE, 3);
        ExpenseCardsPage ec = new ExpenseCardsPage(p.driver);
        assertNotNull(row, "user1's My Transactions should list the Northgate line the web sent. Screen: " + ec.describeScreen());
        System.out.println(">>> the line sent to user1: " + ExpenseCardsPage.receiptPill(row) + " " + row);
        if (row.contains("Upload Receipt")) {
            assertTrue(ec.tapReceiptRowButtonMatching(rx, "Upload Receipt"), "The row's \"Upload Receipt\" should be tappable");
        } else {
            System.out.println("!!! the line reads \"" + ExpenseCardsPage.receiptPill(row) + "\" without \"Upload Receipt\": attaching via Receipt Details → Edit");
            assertTrue(ec.openReceiptMatching(rx), "The Northgate row should open \"Receipt Details\". Screen: " + ec.describeScreen());
            assertTrue(ec.tapInSheet("Edit"), "\"Edit\" should be in Receipt Details. Sheet: " + ec.sheetTexts());
        }
        assertTrue(ec.sheetOpen(ExpenseCardsPage.EDIT_RECEIPT, Duration.ofSeconds(10)), "\"Edit Receipt\" should open. Screen: " + ec.describeScreen());
        assertTrue(ec.attachInEditSheet(NORTHGATE.album(), p::dismissPermissionPrompts), "\"📁  Upload Receipt\" → Image Gallery → album "
                + NORTHGATE.album() + " should attach the image (\"📎 … Change\"). Screen: " + ec.describeScreen());
        assertTrue(ec.typeAfterLabel("MERCHANT / DESCRIPTION", vendor(NORTHGATE)), "MERCHANT / DESCRIPTION should take \"" + vendor(NORTHGATE) + "\"");
        String amount = ec.sheetFieldAfter("AMOUNT");
        if (amount == null || amount.isBlank() || amount.startsWith("Amount (")) {
            assertTrue(ec.typeAfterLabel("AMOUNT", NORTHGATE.amount()), "AMOUNT should take " + NORTHGATE.amount());
        }
        assertTrue(ec.tapSheetContentButton("Save Changes"), "\"Save Changes\" should be tappable");
        assertTrue(ec.waitSheetGone(ExpenseCardsPage.EDIT_RECEIPT, Duration.ofSeconds(90)), "The file goes to S3 and the receipt is saved (\"Changes saved\"). Sheet: "
                + ec.sheetTexts());
        List<String> after = receiptRow(p, NORTHGATE, 2);
        assertNotNull(after, "The Northgate receipt should still be listed. Screen: " + ec.describeScreen());
        System.out.println(">>> Northgate after attaching: " + ExpenseCardsPage.receiptPill(after) + " " + after);
        assertFalse(after.contains("Upload Receipt"), "With its receipt attached the line no longer asks for one: " + after);
        assertTrue(ec.openReceiptMatching(rx), "The Northgate row should open \"Receipt Details\". Screen: " + ec.describeScreen());
        assertFalse(ec.sheetShows("No receipt uploaded", Duration.ofSeconds(2)), "Receipt Details shows the attached file. Sheet: " + ec.sheetTexts());
        ec.closeSheet(ExpenseCardsPage.RECEIPT_DETAILS);
    }

    @Test
    @Order(48)
    @DisplayName("AEC-18 · A receipt uploaded AFTER its statement line exists (web imports Bella Forno Pizzeria 36.30 first): user1's row shows it matched (its status, the linked transaction) or a match suggestion (\"NN%\")")
    void uploadAfterStatementLine() {
        requireDataChanges("the web imports a statement line; user1 uploads its receipt after it");
        Phone p = phone("user1");
        String last4 = kitCard();
        assertFalse(last4.isEmpty(), "user1 has no active card (AEC-09)");
        Map<String, Object> imp = asMap(web(IOS_KIT, "AEC-18 · statement line first", WebSteps.from(STEPS, "importStatementAndroid", statementDir(), run(),
                List.of(line(BELLA, last4)), currency(), "bella")).get(0));
        String banner = String.valueOf(imp.get("banner"));
        System.out.println(">>> web import: " + banner);
        assertTrue(banner.matches("(?is).*imported successfully.*") && !banner.matches("(?is)^0 transactions?.*"), "The Bella Forno statement line import: " + banner);
        upload(p, List.of(BELLA), last4);
        List<String> row = null;
        boolean matched = false;
        for (int i = 0; i < 5 && !matched; i++) {
            row = receiptRow(p, BELLA, 1);
            if (row == null) continue;
            String pill = ExpenseCardsPage.receiptPill(row);
            matched = (!pill.isEmpty() && !pill.equals(ExpenseCardsPage.UNRECONCILED))
                    || row.stream().anyMatch(t -> t.matches("^\\d{1,3}%( match)?$"))
                    || row.stream().anyMatch(t -> t.contains("•••• " + last4) && t.contains("·"));
            if (!matched) sleep(10_000);
        }
        assertNotNull(row, "Bella Forno should be on user1's list");
        System.out.println(">>> Bella Forno after upload: " + ExpenseCardsPage.receiptPill(row) + " " + row);
        assertTrue(matched, "A receipt uploaded after its statement line should show it matched (status / linked transaction) or a match suggestion; the row reads: " + row);
    }

    @Test
    @Order(49)
    @DisplayName("AEC-19 · The top-up user1 asked for while uploading Harrow Lane (\"Request top-up\"): after the web posted it, the web Top-Up To Do lists user1's 18.25")
    void topUpFromUpload() {
        requireDataChanges("reads the web Top-Up To Do (the task is settled in AEC-22)");
        assertTrue(posted, "AEC-16 didn't post Harrow Lane");
        Map<String, Object> t = asMap(web(IOS_KIT, "AEC-19 · Top-Up To Do", WebSteps.from(STEPS, "topUpTask", phone("user1").who().name(), HARROW.total())).get(0));
        System.out.println(">>> Top-Up To Do: " + t);
        assertTrue(Boolean.TRUE.equals(t.get("listed")), "Top-Up To Do should list user1's " + HARROW.amount() + " (asked at upload, created when posted): " + t);
        recordTopUp(HARROW.total(), "Harrow's restore");
    }

    // ================================================================ top-ups

    /** user1's Card Extension row of this amount on the run's card (····last4), or null. */
    private List<String> topUpRow(Phone p, String last4, double amount, String status) {
        ExpenseCardsPage ex = extension(p);
        for (List<String> r : ex.topUpRows(last4)) {
            if (Math.abs(ExpenseCardsPage.topUpAmount(r) - amount) < 0.001 && (status == null || status.equals(ExpenseCardsPage.topUpStatus(r)))) return r;
        }
        return null;
    }

    /** user1 asks for a top-up on the phone: "＋  Request top up" → amount, reason → "Submit request"; the row reads Pending. */
    private void askTopUp(Phone p, String last4, double amount, String reason, boolean checks) {
        ExpenseCardsPage ex = extension(p);
        assertTrue(ex.topUpFabShown(Duration.ofSeconds(8)), "With an active card Card Extension offers \"＋  Request top up\". Screen: " + ex.describeScreen());
        assertTrue(ex.openTopUpRequest(), "\"＋  Request top up\" should open \"Request top up\". Screen: " + ex.describeScreen());
        if (checks) {
            for (String t : List.of("ACTIVE CARD", "TOP UP AMOUNT", "REASON")) {
                assertTrue(ex.sheetShows(t), "\"Request top up\" shows " + t + ". Sheet: " + ex.sheetTexts());
            }
            assertTrue(ex.tapInSheet("Submit request"), "\"Submit request\" should be tappable");
            assertTrue(ex.sheetOpen(ExpenseCardsPage.TOPUP_SHEET, Duration.ofSeconds(3)), "With nothing typed it is refused (\"Enter a valid amount\"): the sheet stays");
            assertTrue(ex.submitTopUpRequest(String.format(Locale.UK, "%.0f", amount), ""), "The amount should take " + amount);
            assertTrue(ex.sheetOpen(ExpenseCardsPage.TOPUP_SHEET, Duration.ofSeconds(3)), "Without a reason it is refused (\"Reason is required\"): the sheet stays");
            assertTrue(ex.submitTopUpRequest("", reason), "The reason should take the text");
        } else {
            assertTrue(ex.submitTopUpRequest(String.format(Locale.UK, "%.0f", amount), reason), "The request should take amount and reason");
        }
        assertTrue(ex.waitSheetGone(ExpenseCardsPage.TOPUP_SHEET, Duration.ofSeconds(15)), "\"Submit request\" closes the sheet (\"Top-up request submitted\"). Sheet: "
                + ex.sheetTexts());
        recordTopUp(amount, reason);
        List<String> row = topUpRow(p, last4, amount, "Pending");
        assertNotNull(row, "Card Extension should list " + amount + " Pending on ····" + last4 + ". Screen: " + ex.describeScreen());
        System.out.println(">>> asked: " + row);
    }

    @Test
    @Order(50)
    @DisplayName("AEC-20 · user1 asks for a 10 top-up (Card Extension → \"＋  Request top up\": nothing / only an amount refused) → \"Submit request\": \"Pending\" on the run's card; the web Top-Up To Do lists it (iOS ICE-20, web CE-20)")
    void askTopUp() {
        requireDataChanges("user1 asks for a 10 top-up (settled by AEC-21)");
        Phone p = phone("user1");
        String last4 = kitCard();
        assertFalse(last4.isEmpty(), "user1 has no active card (AEC-09)");
        askTopUp(p, last4, 10, "e2e Android top-up " + run(), true);
        Map<String, Object> t = asMap(web(IOS_KIT, "AEC-20 · Top-Up To Do", WebSteps.from(STEPS, "topUpTask", p.who().name(), 10)).get(0));
        assertTrue(Boolean.TRUE.equals(t.get("listed")), "The web Top-Up To Do should list user1's 10.00: " + t);
    }

    @Test
    @Order(51)
    @DisplayName("AEC-21 · The web marks the 10 topped up: user1's Card Extension reads \"Completed\"; AVAILABLE goes up by 10 (iOS ICE-21, web CE-21)")
    void fullTopUp() {
        requireDataChanges("the web marks user1's 10 topped up");
        Phone p = phone("user1");
        String last4 = kitCard();
        double before = available(p, last4);
        Map<String, Object> r = asMap(web(IOS_KIT, "AEC-21 · Mark Topped Up", step("settleTopUp", p.who().name(), 10, "mark")).get(0));
        System.out.println(">>> web: " + r.get("said"));
        assertTrue(ok(r), "Web Mark Topped Up: " + r.get("said"));
        forget("openTopUps", "amount", 10.0);
        List<String> row = topUpRow(p, last4, 10, "Completed");
        assertNotNull(row, "Card Extension should read 10.00 \"Completed\" on ····" + last4);
        double after = available(p, last4);
        assertEquals(10.0, round2(after - before), 0.001, "AVAILABLE goes up by 10 (" + before + " → " + after + ")");
    }

    @Test
    @Order(52)
    @DisplayName("AEC-22 · The 18.25 restore would pass the card limit: the web's Mark Topped Up alert says so; a Partial top-up of what fits with a note: user1's Card Extension reads \"Partial\"; AVAILABLE is back at the CARD LIMIT (web CE-22)")
    void partialTopUp() {
        requireDataChanges("the web part-tops-up the Harrow restore");
        assertTrue(posted, "AEC-16 didn't post Harrow Lane (no restore task)");
        Phone p = phone("user1");
        String last4 = kitCard();
        double[] m = money(p, last4);
        double fits = round2(m[0] - m[1]);
        assertTrue(fits > 0 && fits < HARROW.total(), "After AEC-21 the 18.25 restore should pass the limit (CARD LIMIT " + m[0] + ", AVAILABLE " + m[1] + ")");
        Map<String, Object> r = asMap(web(IOS_KIT, "AEC-22 · partial top-up", WebSteps.from(STEPS, "partialTopUp", p.who().name(), HARROW.total(), fits,
                "e2e Android partial " + run())).get(0));
        System.out.println(">>> web: " + r);
        assertTrue(ok(r), "Web partial top-up: " + r.get("said"));
        forget("openTopUps", "amount", HARROW.total());
        assertTrue(String.valueOf(r.get("alert")).matches("(?is).*would exceed the card limit.*"), "The web warns the restore would exceed the limit: " + r.get("alert"));
        List<String> soft = new ArrayList<>();
        if (!Boolean.TRUE.equals(r.get("offNoNote"))) soft.add("Submit Partial Top-Up was on without a note");
        ExpenseCardsPage ex = extension(p);
        List<List<String>> rows = ex.topUpRows(last4);
        System.out.println(">>> top-ups on ····" + last4 + ": " + rows);
        assertTrue(rows.stream().anyMatch(t -> "Partial".equals(ExpenseCardsPage.topUpStatus(t))), "Card Extension should read a \"Partial\" top-up on ····" + last4 + ": " + rows);
        double after = available(p, last4);
        assertEquals(m[0], after, 0.001, "AVAILABLE is back at the CARD LIMIT (" + m[1] + " → " + after + ")");
        assertTrue(soft.isEmpty(), "Seen on the web: " + soft);
    }

    @Test
    @Order(53)
    @DisplayName("AEC-23 · user1 asks for 5 more; the web skips it: user1 reads \"Skipped\", AVAILABLE unchanged; \"Top-up details\" (Amount, Status, Reason) → \"View history\" → \"Top-up history\" (iOS ICE-22, web CE-23)")
    void skippedTopUp() {
        requireDataChanges("user1 asks for 5; the web skips it");
        Phone p = phone("user1");
        String last4 = kitCard();
        assertFalse(last4.isEmpty(), "user1 has no active card (AEC-09)");
        String reason = "e2e Android top-up skip " + run();
        askTopUp(p, last4, 5, reason, false);
        double before = available(p, last4);
        Map<String, Object> r = asMap(web(IOS_KIT, "AEC-23 · Skip", step("settleTopUp", p.who().name(), 5, "skip")).get(0));
        System.out.println(">>> web: " + r.get("said"));
        assertTrue(ok(r), "Web Skip: " + r.get("said"));
        forget("openTopUps", "amount", 5.0);
        assertNotNull(topUpRow(p, last4, 5, "Skipped"), "Card Extension should read 5.00 \"Skipped\" on ····" + last4);
        assertEquals(before, available(p, last4), 0.001, "A skipped top-up leaves AVAILABLE unchanged");
        ExpenseCardsPage ex = extension(p);
        assertTrue(ex.openTopUp(t -> t.contains("····" + last4) && "Skipped".equals(ExpenseCardsPage.topUpStatus(t))
                && Math.abs(ExpenseCardsPage.topUpAmount(t) - 5) < 0.001), "The skipped row should open \"Top-up details\". Screen: " + ex.describeScreen());
        System.out.println(">>> top-up details: " + ex.sheetTexts());
        assertTrue(ex.sheetShows("Amount") && ex.sheetShows("Status"), "\"Top-up details\" shows Amount and Status. Sheet: " + ex.sheetTexts());
        assertEquals("Skipped", ex.sheetValueAfter("Status"), "Status reads Skipped");
        assertEquals(reason, ex.sheetValueAfter("Reason"), "Reason reads what user1 typed");
        assertTrue(ex.tapInSheet("View history"), "\"View history\" should be tappable");
        assertTrue(ex.sheetOpen(ExpenseCardsPage.TOPUP_HISTORY, Duration.ofSeconds(8)), "\"Top-up history\" should open. Screen: " + ex.describeScreen());
        System.out.println(">>> top-up history: " + ex.sheetTexts());
        ex.closeSheet(ExpenseCardsPage.TOPUP_HISTORY);
        ex.closeSheet(ExpenseCardsPage.TOPUP_DETAILS);
    }

    // ================================================================ coordinator coding

    /** The coordinator for AEC-30…33: user3 when a third phone is connected, else user2 (moved into user1's department). */
    private Phone coordinator() {
        return coordIsUser2() ? phone("user2") : phone("user3");
    }

    private boolean coordIsUser2() {
        return !slotConfigured("user3");
    }

    /**
     * Puts back what AEC-30 changed for user2 as the coordinator: level 1 = user2 again (when still changed) and user2's
     * department / designation (recorded in kit-state "user2Profile"). Then the Samsung re-reads user2 after a relaunch.
     */
    private void putBackUser2() {
        Object levels = KitState.read(KIT).get("levelsChanged");
        if (levels != null && !String.valueOf(levels).isBlank()) {
            Map<String, Object> back = asMap(web(IOS_KIT, "level 1 back to user2", step("setCardLevels", String.valueOf(levels), List.of(person("user2")))).get(0));
            System.out.println(">>> web: level 1 back to user2: " + back.get("saved"));
            if (String.valueOf(back.get("saved")).matches("(?is).*(saved successfully|builder closed).*")) kit("levelsChanged", null);
        }
        Map<String, Object> prof = kitMap("user2Profile");
        if (prof == null) return;
        Map<String, Object> r = asMap(web(IOS_KIT, "user2's department back", WebSteps.from("./profile.mjs", "putProfileBack", prof.get("who"), prof.get("was"))).get(0));
        System.out.println(">>> web: user2 back to " + prof.get("was") + ": " + r);
        kit("user2Profile", null);
        System.out.println(">>> user2 on the phone after a relaunch: " + phone("user2").refreshIdentity(project()));
    }

    @Test
    @Order(60)
    @DisplayName("AEC-30 · Coordinator coding on for the run (web: \"Require Coordinator Coding\" on, the coordinator of user1's department — user3, or with two phones user2 moved into that department, its level 1 handed to another user; all recorded): user1 uploads Fenwick Newsagent and Crown Barbers, the web matches them; user3's \"Pending Coding\" → \"Coding Queue\" lists both")
    void codingSetup() {
        requireDataChanges("turns coordinator coding on and sets coordinators for the run (AEC-33 puts them back); user1 uploads two receipts");
        Phone p1 = phone("user1");
        Phone p3 = coordinator();
        String last4 = kitCard();
        assertFalse(last4.isEmpty(), "user1 has no active card (AEC-09)");
        String d = dept();
        if (coordIsUser2()) {
            // No third phone: user2 is the coordinator. The web offers coordinators only from the holder's department
            // (SettingsPage.jsx coordPickerItems), so user2 moves into user1's department and designation for AEC-30…33
            // (recorded; AEC-33 and the SWEEP put it back: roles.js ensureUsers / restoreUsers). Level 1 of that department
            // goes to another user (any but the two phone users), so in AEC-31 user2 codes as a coordinator who isn't an
            // approver; AEC-32 makes user2 the level-1 approver again.
            Map<String, Object> to = new LinkedHashMap<>();
            to.put("department", d);
            to.put("designation", p1.who().designation());
            Map<String, Object> mv = asMap(web(IOS_KIT, "AEC-30 · user2 into " + d,
                    WebSteps.from("./profile.mjs", "moveProfile", person("user2"), to)).get(0));
            if (kitMap("user2Profile") == null) {
                Map<String, Object> rec2 = new LinkedHashMap<>();
                rec2.put("who", person("user2"));
                rec2.put("was", mv.get("before"));
                kit("user2Profile", rec2);
            }
            System.out.println(">>> web: user2 " + mv.get("before") + " → " + mv.get("after") + " (" + mv.get("said") + ")");
            System.out.println(">>> user2 on the phone after a relaunch: " + p3.refreshIdentity(project()));
            Map<String, Object> other = new LinkedHashMap<>();
            other.put("any", true);
            other.put("exclude", List.of(p1.who().name(), p3.who().name()));
            Map<String, Object> lv = asMap(web(IOS_KIT, "AEC-30 · " + d + " level 1 to another user", step("setCardLevels", d, List.of(other))).get(0));
            kit("levelsChanged", d);
            System.out.println(">>> web: " + d + " level 1 → " + lv.get("picked") + ": " + lv.get("saved"));
            assertTrue(String.valueOf(lv.get("saved")).matches("(?is).*(saved successfully|builder closed).*"), d + "'s card level 1 wasn't moved off user2: " + lv);
        }
        List<Object> w = web(IOS_KIT, "AEC-30 · coding on, coordinators",
                WebSteps.from(STEPS, "setCodingRequired", true),
                WebSteps.from(STEPS, "setCoordinators", d, List.of(person(p3.slot)), true));
        Map<String, Object> sw = asMap(w.get(0));
        Map<String, Object> co = asMap(w.get(1));
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("department", d);
        rec.put("codingBefore", sw.get("before"));
        rec.put("coordinatorsBefore", co.get("before"));
        kit("codingBefore", rec);
        System.out.println(">>> web: coding " + sw + " · coordinators " + co);
        assertNotNull(co.get("after"), "The web didn't save " + d + "'s coordinator row: " + co);
        assertTrue(strings(co.get("missing")).isEmpty(), p3.slot + " couldn't be made " + d + "'s coordinator — the web's picker lists only that "
                + "department's users (SettingsPage.jsx coordPickerItems): " + co);

        upload(p1, List.of(FENWICK, CROWN), last4);
        List<Object> m = web(IOS_KIT, "AEC-30 · statement and match",
                WebSteps.from(STEPS, "importStatementAndroid", statementDir(), run(), List.of(line(FENWICK, last4), line(CROWN, last4)), currency(), "coding"),
                step("matchReceipt", vendor(FENWICK), FENWICK.total()),
                step("matchReceipt", vendor(CROWN), CROWN.total()));
        System.out.println(">>> web: " + m);
        String banner = String.valueOf(asMap(m.get(0)).get("banner"));
        assertTrue(banner.matches("(?is).*imported successfully.*") && !banner.matches("(?is)^0 transactions?.*"), "The statement import: " + banner);

        boolean both = false;
        for (int i = 0; i < 3 && !both; i++) {
            ExpenseCardsPage cq = codingQueue(p3);
            both = cq.codingListed(vendor(FENWICK), Duration.ofSeconds(10)) && cq.codingListed(vendor(CROWN), Duration.ofSeconds(5));
        }
        assertTrue(both, p3.slot + "'s Coding Queue should list Fenwick and Crown (web: " + m + "). Screen: " + new ExpenseCardsPage(p3.driver).describeScreen());
        codingReady = true;
    }

    @Test
    @Order(61)
    @DisplayName("AEC-31 · user3 (coordinator, not an approver) codes Fenwick: \"Code Receipt\" → a cost code → \"Submit for Approval\": it leaves the Coding Queue and waits in user2's Approval Queue (level 1)")
    void coordinatorCodes() {
        requireDataChanges("the coordinator codes Fenwick and sends it for approval");
        assertTrue(codingReady, "AEC-30 didn't set coordinator coding up");
        Phone p3 = coordinator();
        ExpenseCardsPage cq = codingQueue(p3);
        assertTrue(cq.openCoding(vendor(FENWICK)), "Fenwick should open \"Code Receipt\". Screen: " + cq.describeScreen());
        System.out.println(">>> Code Receipt: " + cq.sheetTexts());
        String code = cq.pickCostCode("12-001");
        assertFalse(code.isEmpty(), "A cost code should be picked in \"Select Cost Code\". Screen: " + cq.describeScreen());
        boolean submit = cq.sheetHasButton(ExpenseCardsPage.SUBMIT_CODING);
        if (!submit && cq.sheetHasButton(ExpenseCardsPage.APPROVE_CODING)) {
            fail(p3.slot + " is offered only \"Approve & Submit\" (Android decides by is_approver of ANY department: CardCodingQueueFragment.kt:406) — "
                    + "not tapped: it would approve level 1 as user3. Sheet: " + cq.sheetTexts());
        }
        assertTrue(submit, "\"Submit for Approval\" should be offered. Sheet: " + cq.sheetTexts());
        assertTrue(cq.tapInSheet(ExpenseCardsPage.SUBMIT_CODING), "\"Submit for Approval\" should be tappable");
        assertTrue(cq.waitSheetGone(ExpenseCardsPage.CODE_SHEET, Duration.ofSeconds(15)), "The sheet closes (\"Submitted for approval\"). Sheet: " + cq.sheetTexts());
        cq = codingQueue(p3);
        assertFalse(cq.codingListed(vendor(FENWICK), Duration.ofSeconds(4)), "Fenwick leaves the Coding Queue once coded");

        if (coordIsUser2()) {
            // user2 coded it; level 1 is another user (AEC-30), whose queue is on the web.
            Object listed = web(IOS_KIT, "AEC-31 · Fenwick in the web Approval Queue", step("inApprovalQueue", vendor(FENWICK))).get(0);
            assertEquals(Boolean.TRUE, listed, "Coded Fenwick should wait for level 1 (the web Approval Queue lists it)");
            return;
        }
        ExpenseCardsPage q = queue(phone("user2"));
        q.openQueueTab(ExpenseCardsPage.TAB_RECEIPTS);
        assertTrue(q.openQueueReceipt(merchantRegex(FENWICK), Duration.ofSeconds(30)), "Fenwick should wait in user2's Approval Queue. Screen: " + q.describeScreen());
        System.out.println(">>> user2's Fenwick: " + q.sheetTexts());
        assertTrue(q.sheetHasButton("Approve"), "user2 is the level-1 approver of the coded receipt. Sheet: " + q.sheetTexts());
        q.closeSheet(ExpenseCardsPage.RECEIPT_DETAILS);
    }

    @Test
    @Order(62)
    @DisplayName("AEC-32 · A coordinator who is also the level-1 approver (web: user3 joins level 1 beside user2 for the run) codes Crown: \"Approve & Submit\": level 1 is approved by the coding; user1 reads \"Approved\" with user3 on Level 1 in \"Approval Progress\"; level 1 put back")
    void approverCodes() {
        requireDataChanges("the coordinator joins level 1 for the run and codes Crown with \"Approve & Submit\" (approves level 1; can't be undone)");
        assertTrue(codingReady, "AEC-30 didn't set coordinator coding up");
        Phone p3 = coordinator();
        String d = dept();
        // With user2 as the coordinator, level 1 = user2 again (AEC-30 moved it to another user).
        List<Object> lvUsers = coordIsUser2() ? List.of(person("user2")) : List.of(person("user2"), person("user3"));
        Map<String, Object> lv = asMap(web(IOS_KIT, "AEC-32 · the coordinator on level 1", step("setCardLevels", d, lvUsers)).get(0));
        kit("levelsChanged", d);
        System.out.println(">>> web: level 1 = " + lvUsers + ": " + lv.get("saved"));
        try {
            assertTrue(String.valueOf(lv.get("saved")).matches("(?is).*(saved successfully|builder closed).*"), d + "'s card levels were not saved: " + lv);
            ExpenseCardsPage cq = null;
            boolean approve = false;
            for (int i = 0; i < 3 && !approve; i++) {
                cq = codingQueue(p3);
                assertTrue(cq.openCoding(vendor(CROWN)), "Crown should open \"Code Receipt\". Screen: " + cq.describeScreen());
                approve = cq.sheetHasButton(ExpenseCardsPage.APPROVE_CODING);
                if (!approve) {
                    cq.closeSheet(ExpenseCardsPage.CODE_SHEET);
                    p3.relaunch(); // metadata (is_approver) is read when the tool opens
                }
            }
            assertTrue(approve, "A coordinator who approves gets \"Approve & Submit\". Sheet: " + cq.sheetTexts());
            String code = cq.pickCostCode("12-001");
            assertFalse(code.isEmpty(), "A cost code should be picked. Screen: " + cq.describeScreen());
            assertTrue(cq.tapInSheet(ExpenseCardsPage.APPROVE_CODING), "\"Approve & Submit\" should be tappable");
            assertTrue(cq.waitSheetGone(ExpenseCardsPage.CODE_SHEET, Duration.ofSeconds(15)), "The sheet closes (\"Approved & submitted\"). Sheet: " + cq.sheetTexts());
            forget("openReceipts", "vendor", vendor(CROWN));
        } finally {
            Map<String, Object> back = asMap(web(IOS_KIT, "AEC-32 · level 1 back to user2", step("setCardLevels", d, List.of(person("user2")))).get(0));
            System.out.println(">>> web: level 1 back to user2: " + back.get("saved"));
            if (String.valueOf(back.get("saved")).matches("(?is).*(saved successfully|builder closed).*")) kit("levelsChanged", null);
        }

        Phone p1 = phone("user1");
        List<String> row = null;
        for (int i = 0; i < 3; i++) {
            row = receiptRow(p1, CROWN, 1);
            if (row != null && "Approved".equals(ExpenseCardsPage.receiptPill(row))) break;
            sleep(5000);
        }
        assertNotNull(row, "Crown should be on user1's list");
        System.out.println(">>> user1's Crown: " + row);
        assertEquals("Approved", ExpenseCardsPage.receiptPill(row), "Level 1 is approved by the coding (one level): Crown reads \"Approved\": " + row);
        ExpenseCardsPage ec = new ExpenseCardsPage(p1.driver);
        assertTrue(ec.openReceiptMatching(merchantRegex(CROWN)), "Crown should open \"Receipt Details\"");
        List<String> sheet = ec.sheetTexts();
        for (int i = 0; i < 4 && !sheet.contains("Approval Progress"); i++) {
            ec.sheetSeek(org.openqa.selenium.By.xpath("//*[@text='Approval Progress']"), 2);
            sheet = ec.sheetTexts();
        }
        System.out.println(">>> Crown details: " + sheet);
        String approver = p3.who().name();
        assertTrue(sheet.stream().anyMatch(t -> t.contains(approver)) && sheet.stream().anyMatch(t -> t.contains("Level 1")),
                "\"Approval Progress\" shows " + approver + " on Level 1: " + sheet);
        ec.closeSheet(ExpenseCardsPage.RECEIPT_DETAILS);
    }

    @Test
    @Order(63)
    @DisplayName("AEC-33 · The web puts coordinator coding back as recorded (the switch and user1's department's coordinator row): user3's \"Pending Coding\" tile goes")
    void codingPutBack() {
        requireDataChanges("puts the coordinator settings back as AEC-30 recorded them");
        try {
            Map<String, Object> rec = kitMap("codingBefore");
            assertTrue(rec != null, "AEC-30 changed nothing");
            List<Object> w = web(IOS_KIT, "AEC-33 · put coding back",
                    WebSteps.from(STEPS, "putCoordinatorsBack", String.valueOf(rec.get("department")), rec.get("coordinatorsBefore")),
                    WebSteps.from(STEPS, "setCodingRequired", Boolean.TRUE.equals(rec.get("codingBefore"))));
            System.out.println(">>> web: " + w);
            assertFalse(String.valueOf(w.get(0)).contains("NOT put back"), "The coordinator row: " + w.get(0));
            kit("codingBefore", null);
        } finally {
            putBackUser2(); // user2's department and level 1, whatever happened above
        }
        Phone c = coordinator();
        ExpenseCardsPage ec = landingAfterRights(c);
        boolean tile = ec.hasText(ExpenseCardsPage.CODING_SUB, Duration.ofSeconds(4));
        assertFalse(tile, "With coding back off " + c.slot + " has no \"Pending Coding\" tile. Tiles: " + ec.tiles());
    }

    // ================================================================ SWEEP

    @Test
    @Order(99)
    @DisplayName("SWEEP · user1 deletes this run's receipts and card requests that can still be deleted; the web skips this run's pending top-ups, puts the request cap, coordinator coding and level 1 back if a case didn't, and reactivates the run's card if it is still suspended (posted / approved receipts, settled top-ups, the run's card and the previous card's suspension stay)")
    void sweep() {
        requireDataChanges("deletes this run's leftovers and puts back what a case didn't");
        try {
            putBackUser2(); // user2's department / level 1 when AEC-30…33 left them changed
        } catch (AssertionError | RuntimeException e) {
            System.out.println("!!! SWEEP: user2's department / level 1 NOT put back: " + e.getMessage());
        }
        Phone p = phone("user1");
        String holder = p.who().name();
        List<String> out = new ArrayList<>();
        List<String> notDone = new ArrayList<>();
        for (Map<String, Object> e : ofThisRun("openReceipts")) {
            String v = String.valueOf(e.get("vendor"));
            ExpenseCardsPage ec = receipts(p);
            ec.setSearch(String.valueOf(e.get("amount")));
            List<String> row = ec.receiptRowTexts(v);
            if (row == null) {
                out.add("already gone: " + v);
            } else if (!ec.receiptHasTrash(v)) {
                out.add("kept (" + ExpenseCardsPage.receiptPill(row) + "): " + v);
            } else if (ec.tapReceiptTrash(v) && ec.tapDialogButton("Delete") && ec.waitReceiptRowGone(v, Duration.ofSeconds(20))) {
                out.add("deleted: " + v);
            } else {
                notDone.add("receipt NOT deleted: " + v + " (" + ec.describeScreen() + ")");
                continue;
            }
            forget("openReceipts", "vendor", v);
        }
        for (Map<String, Object> e : ofThisRun("openRequests")) {
            if (!(e.get("limit") instanceof Number lim)) continue;
            ExpenseCardsPage ec = cards(p);
            Predicate<List<String>> mine = requestRow(lim.intValue());
            if (!ec.hasCardRow(mine)) {
                out.add("request already gone (" + e.get("what") + ")");
            } else if (phoneDelete(ec, mine)) {
                out.add("request deleted (" + e.get("what") + ", limit " + lim + ")");
            } else {
                notDone.add("request NOT deleted (" + e.get("what") + ", limit " + lim + "): " + ec.describeScreen());
                continue;
            }
            forget("openRequests", "limit", lim);
        }
        List<WebSteps.Step> steps = new ArrayList<>();
        List<String> what = new ArrayList<>();
        for (Map<String, Object> e : ofThisRun("openTopUps")) {
            if (!(e.get("amount") instanceof Number a)) continue;
            steps.add(WebSteps.from(STEPS, "topUpTask", holder, a.doubleValue()));
            what.add("topUp:" + a.doubleValue());
        }
        Map<String, Object> cap = kitMap("capBefore");
        if (cap != null) {
            steps.add(WebSteps.from(STEPS, "setRequestCap", cap));
            what.add("cap");
        }
        Map<String, Object> coding = kitMap("codingBefore");
        if (coding != null) {
            steps.add(WebSteps.from(STEPS, "putCoordinatorsBack", String.valueOf(coding.get("department")), coding.get("coordinatorsBefore")));
            steps.add(WebSteps.from(STEPS, "setCodingRequired", Boolean.TRUE.equals(coding.get("codingBefore"))));
            what.add("coordinators");
            what.add("coding");
        }
        Object webCard = KitState.read(KIT).get("webCardActive");
        if (webCard != null && !String.valueOf(webCard).isBlank()) {
            steps.add(WebSteps.from(STEPS, "suspendCard", holder, String.valueOf(webCard)));
            what.add("suspendWebCard");
        }
        Object levels = KitState.read(KIT).get("levelsChanged");
        if (levels != null && !String.valueOf(levels).isBlank()) {
            steps.add(step("setCardLevels", String.valueOf(levels), List.of(person("user2"))));
            what.add("levels");
        }
        Object susp = KitState.read(KIT).get("suspendedRunCard");
        if (susp != null && !String.valueOf(susp).isBlank()) {
            steps.add(WebSteps.from(STEPS, "reactivateCard", holder, String.valueOf(susp)));
            what.add("reactivate");
        }
        if (!steps.isEmpty()) {
            List<Object> r = web(IOS_KIT, "SWEEP · web", steps.toArray(new WebSteps.Step[0]));
            List<WebSteps.Step> skips = new ArrayList<>();
            for (int i = 0; i < what.size(); i++) {
                String k = what.get(i);
                Map<String, Object> res = asMap(r.get(i));
                if (k.startsWith("topUp:")) {
                    double a = Double.parseDouble(k.substring(6));
                    if (Boolean.TRUE.equals(res.get("listed"))) skips.add(step("settleTopUp", holder, a, "skip"));
                    else forget("openTopUps", "amount", a);
                } else if (k.equals("cap")) {
                    out.add("request cap put back: " + res.get("said"));
                    kit("capBefore", null);
                } else if (k.equals("coordinators")) {
                    out.add("coordinators: " + r.get(i));
                } else if (k.equals("coding")) {
                    out.add("coordinator coding back: " + res.get("said"));
                    kit("codingBefore", null);
                } else if (k.equals("suspendWebCard")) {
                    if (ok(res)) {
                        out.add("the web's card suspended (one live card)");
                        kit("webCardActive", null);
                    } else {
                        notDone.add("the web's card NOT suspended: " + res.get("said"));
                    }
                } else if (k.equals("levels")) {
                    out.add("level 1 back to user2: " + res.get("saved"));
                    kit("levelsChanged", null);
                } else if (k.equals("reactivate")) {
                    if (ok(res)) {
                        out.add("run's card reactivated");
                        kit("suspendedRunCard", null);
                    } else {
                        notDone.add("run's card NOT reactivated: " + res.get("said"));
                    }
                }
            }
            if (!skips.isEmpty()) {
                List<Object> s = web(IOS_KIT, "SWEEP · skip pending top-ups", skips.toArray(new WebSteps.Step[0]));
                for (int i = 0; i < s.size(); i++) {
                    Map<String, Object> res = asMap(s.get(i));
                    double a = ((Number) skips.get(i).args().get(1)).doubleValue();
                    if (ok(res)) {
                        out.add("pending top-up " + a + " skipped");
                        forget("openTopUps", "amount", a);
                    } else {
                        notDone.add("top-up " + a + " NOT skipped: " + res.get("said"));
                    }
                }
            }
        }
        out.forEach(s -> System.out.println(">>> SWEEP " + s));
        notDone.forEach(s -> System.out.println("!!! SWEEP " + s));
        assertTrue(notDone.isEmpty(), "SWEEP left: " + notDone);
    }
}
