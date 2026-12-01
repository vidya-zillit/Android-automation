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
 * Tools → SUPPORTING ARTISTES / EXTRAS — the artiste's own "Extras Portal" (one
 * Activity, fragments, XML ids; code survey of origin/development, 21 Nov 2026).
 * Toolbar titles are CAPS: "EXTRAS PORTAL", "VOUCHERS", "QUERIES", "QUERY",
 * "PROFILE", "EDIT DETAILS", "PRODUCTIONS", "PAY"; a voucher shows its code.
 *
 * <ul>
 *   <li>Dashboard: "Welcome back, &lt;name&gt;", hero "Action needed — voucher
 *       awaiting signature" (heroBtn "Review &amp; sign"), WORK rows (rowVouchers /
 *       rowProductions / rowPay), MY ACCOUNT rows (rowQueries / rowProfile).</li>
 *   <li>A user with no artiste record gets "Not added as an artiste" and the
 *       portal closes.</li>
 *   <li>My Vouchers: chips All / To sign / Signed / Paid (with counts), no "Export
 *       all". A voucher: Call / Wrap / Meal / Category, Pay breakdown, Gross Total,
 *       Export PDF, and "Sign" (only while the day is submitted and unsigned) →
 *       dialog Type / Draw + two consents → "Sign".</li>
 *   <li>Queries: "New" → dialog Voucher / Title / Describe → "Raise"; thread with
 *       "Resolve" (the artiste can resolve) and "Send reply".</li>
 * </ul>
 */
public class SaPortalPage extends IdScreenPage {

    public static final String[] TOOL_NAMES = {"Supporting Artistes / Extras", "Supporting Artistes", "Extras"};

    public SaPortalPage(AndroidDriver driver) {
        super(driver);
    }

    public boolean notAnArtiste() {
        boolean shown = hasText("Not added as an artiste", Duration.ofSeconds(3));
        if (shown) tapDialogButton("OK");
        return shown;
    }

    /**
     * The portal's dashboard. Its title is "EXTRAS PORTAL" (sa_extras_portal_title on origin/development) or
     * "ARTISTE PORTAL" (the Zillit Dev build on the phone, 23 Nov), so either counts.
     */
    public boolean isDashboard(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        boolean titled = false;
        do {
            String t = toolbarTitle();
            if (t.equalsIgnoreCase("EXTRAS PORTAL") || t.equalsIgnoreCase("ARTISTE PORTAL")) { titled = true; break; }
            pause(500);
        } while (System.currentTimeMillis() < deadline);
        return titled && shown("headSub", Duration.ofSeconds(15));
    }

    public String welcome() { return textOf("headSub"); }

    public boolean heroShown() { return shown("heroCard", Duration.ofSeconds(2)); }

    public String heroTitle() { return textOf("heroTitle"); }

    /** A dashboard row's title / sub (mrTitle / mrSub inside rowVouchers …). */
    public String[] dashRow(String rowId) {
        WebElement r = el(rowId);
        if (r == null) {
            scrollToId(rowId);
            r = el(rowId);
        }
        if (r == null) return new String[]{"", ""};
        try {
            return new String[]{childText(r, "mrTitle"), childText(r, "mrSub")};
        } catch (WebDriverException e) {
            return new String[]{"", ""};
        }
    }

    private String childText(WebElement parent, String id) {
        List<WebElement> e = parent.findElements(byId(id));
        return e.isEmpty() ? "" : String.valueOf(e.get(0).getText()).trim();
    }

    /** The dashboard rows' visible titles, for builds whose row ids differ (A001T's 30 Sep build, 23 Nov). */
    private static final java.util.Map<String, String> ROW_TITLES = java.util.Map.of(
            "rowVouchers", "My Vouchers", "rowProductions", "Productions", "rowPay", "Pay History",
            "rowQueries", "Queries", "rowProfile", "Profile");

    public boolean openDashRow(String rowId, String title) {
        try {
            driver.findElement(io.appium.java_client.AppiumBy.androidUIAutomator(
                    "new UiScrollable(new UiSelector().scrollable(true)).scrollToBeginning(10)"));
        } catch (WebDriverException ignored) {
        }
        scrollToId(rowId);
        if (tapId(rowId) && waitToolbarTitle(title, Duration.ofSeconds(15))) return true;
        String label = ROW_TITLES.get(rowId);
        if (label == null || !toolbarTitle().matches("(?i)(EXTRAS|ARTISTE) PORTAL")) return false;
        return scrollToText(label) && tapText(label) && waitToolbarTitle(title, Duration.ofSeconds(15));
    }

    // ---------------- vouchers ----------------

    public List<String> chips() {
        List<String> out = new ArrayList<>();
        for (String id : new String[]{"chipAll", "chipPending", "chipSigned", "chipPaid"}) out.add(textOf(id));
        return out;
    }

    /** Voucher rows (code / title + status) in ALL VOUCHERS. */
    public List<String> voucherStatuses() { return texts("rvStatus"); }

    public List<String> voucherTitles() { return texts("rvTitle"); }

    /** Opens the first voucher whose row title or sub contains {@code text}; "" = the first row. */
    public boolean openVoucher(String text) {
        try {
            List<WebElement> rows = driver.findElements(byId("rvTitle"));
            for (int i = 0; i < 2 && rows.isEmpty(); i++) {
                swipeUp();
                rows = driver.findElements(byId("rvTitle"));
            }
            for (WebElement t : rows) {
                String s = String.valueOf(t.getText());
                if (text.isEmpty() || s.contains(text)) {
                    t.click();
                    return waitLoaded(Duration.ofSeconds(30), "hCode", "dGross");
                }
            }
            // ACTION NEEDED card
            if (text.isEmpty() && tapId("avBtn")) return waitLoaded(Duration.ofSeconds(30), "hCode", "dGross");
        } catch (WebDriverException ignored) {
        }
        return false;
    }

    /** ACTION NEEDED → "Review & Sign" on the first voucher waiting for a signature. */
    public boolean openActionNeeded() {
        scrollToId("avBtn");
        if (!tapId("avBtn")) return false;
        return waitLoaded(Duration.ofSeconds(30), "hCode", "dGross");
    }

    public boolean signButtonShown() {
        scrollToId("signBtn");
        return shown("signBtn", Duration.ofSeconds(2));
    }

    public boolean signedCardShown() {
        scrollToId("signCard");
        return shown("signCard", Duration.ofSeconds(2)) || hasTextContaining("Signed by", Duration.ofSeconds(2));
    }

    /** Opens the sign dialog; true when its title shows. */
    public boolean openSignDialog() {
        if (!tapId("signBtn")) return false;
        return hasText("Sign voucher", Duration.ofSeconds(6));
    }

    /** The dialog's Sign button (the page has a second "signBtn" underneath: take the last one). */
    private WebElement dialogSign() {
        try {
            List<WebElement> b = driver.findElements(byId("signBtn"));
            return b.isEmpty() ? null : b.get(b.size() - 1);
        } catch (WebDriverException e) {
            return null;
        }
    }

    /** "enabled (alpha 1) only with both boxes ticked and a signature" — read enabled + checkbox states. */
    public boolean dialogSignReady() {
        WebElement b = dialogSign();
        try {
            return b != null && b.isEnabled()
                    && "true".equals(el("consentAccuracy").getAttribute("checked"))
                    && "true".equals(el("consentEsign").getAttribute("checked"));
        } catch (WebDriverException | NullPointerException e) {
            return false;
        }
    }

    public void typeSignature(String fullName) {
        tapId("segType");
        typeIn("typeInput", fullName);
    }

    public void tick(String checkboxId) {
        WebElement c = el(checkboxId);
        try {
            if (c != null && !"true".equals(c.getAttribute("checked"))) c.click();
        } catch (WebDriverException ignored) {
        }
        pause(400);
    }

    public boolean tapDialogSign() {
        WebElement b = dialogSign();
        if (b == null) return false;
        try {
            b.click();
        } catch (WebDriverException e) {
            return false;
        }
        pause(3000);
        return true;
    }

    public void cancelSignDialog() {
        if (!tapId("cancelBtn")) back();
    }

    /** "Export PDF" → toast + the system chooser; backs out without opening anything. */
    public boolean exportPdfOpensChooser() {
        scrollToId("exportBtn");
        if (!tapId("exportBtn")) return false;
        // The PDF is built first; the chooser can take longer than 4 s (24 Nov, ASA-03): watched for up to 15 s.
        boolean left = false;
        long deadline = System.currentTimeMillis() + 15_000;
        while (!left && System.currentTimeMillis() < deadline) {
            pause(1000);
            left = !driver.getCurrentPackage().contains("zillit")
                    || present(AppiumBy.id("android:id/resolver_list"), Duration.ofMillis(300))
                    || present(AppiumBy.id("android:id/chooser_header"), Duration.ofMillis(300))
                    || hasTextContaining("Voucher PDF", Duration.ofMillis(300));
        }
        back();
        pause(1000);
        if (!driver.getCurrentPackage().contains("zillit")) back();
        return left;
    }

    // ---------------- queries ----------------

    public List<String> queryTitles() { return texts("qrTitle"); }

    /** "New" → dialog: voucher spinner (pick by text), Title, Describe → Raise. */
    public boolean raiseQuery(String voucherText, String title, String body) {
        if (!tapId("newBtn")) return false;
        if (!hasText("Raise", Duration.ofSeconds(6))) return false;
        pause(1500); // vouchers load into the spinner
        try {
            List<WebElement> spinners = driver.findElements(By.className("android.widget.Spinner"));
            if (!spinners.isEmpty() && !voucherText.isEmpty()) {
                spinners.get(0).click();
                pause(1000);
                boolean picked = false;
                for (WebElement o : driver.findElements(AppiumBy.id("android:id/text1"))) {
                    if (String.valueOf(o.getText()).contains(voucherText)) {
                        o.click();
                        picked = true;
                        break;
                    }
                }
                if (!picked) back();
            }
        } catch (WebDriverException ignored) {
        }
        typeInField("Title", title);
        typeInField("Describe the issue", body);
        tapDialogButton("Raise");
        pause(3000);
        return true;
    }

    public boolean openQueryThread(String title) {
        tapId("segAll");
        for (WebElement t : rowsById("qrTitle")) {
            try {
                if (String.valueOf(t.getText()).contains(title)) {
                    t.click();
                    return waitToolbarTitle("QUERY", Duration.ofSeconds(15)) && waitLoaded(Duration.ofSeconds(20), "threadEyebrow", "replyInput");
                }
            } catch (WebDriverException ignored) {
            }
        }
        return false;
    }

    private List<WebElement> rowsById(String id) {
        try {
            return driver.findElements(byId(id));
        } catch (WebDriverException e) {
            return List.of();
        }
    }

    /** Thread composer ("Reply to <name>…") → "Send reply"; true once the text is in the thread. */
    public boolean sendReply(String text) {
        scrollToId("replyInput");
        typeIn("replyInput", text);
        if (!tapId("sendBtn")) return false;
        pause(2500);
        return hasTextContaining(text, Duration.ofSeconds(10)) || scrollToText(text);
    }

    /** Thread "Resolve" (no confirmation) → the pill reads Resolved and the button "Reopen". */
    public boolean resolve() {
        scrollToTop();
        if (!"Resolve".equalsIgnoreCase(textOf("resolveBtn")) && !hasText("Resolve", Duration.ofSeconds(2))) return false;
        if (!tapId("resolveBtn")) tapText("Resolve");
        pause(2500);
        return hasText("Resolved", Duration.ofSeconds(10)) || hasText("Reopen", Duration.ofSeconds(3));
    }

    // ---------------- profile ----------------

    /** Edit details: the EditText of the field whose CAPS label starts with {@code label}. */
    public WebElement fieldByLabel(String label) {
        String up = label.toUpperCase();
        try {
            driver.findElement(AppiumBy.androidUIAutomator(
                    "new UiScrollable(new UiSelector().scrollable(true)).scrollIntoView(new UiSelector().textStartsWith(\"" + up + "\"))"));
        } catch (WebDriverException ignored) {
        }
        try {
            List<WebElement> f = driver.findElements(By.xpath("//*[starts-with(@text,'" + up.replace("'", "")
                    + "')]/following::android.widget.EditText[1]"));
            return f.isEmpty() ? null : f.get(0);
        } catch (WebDriverException e) {
            return null;
        }
    }

    public String fieldValue(String label) {
        WebElement f = fieldByLabel(label);
        try {
            return f == null ? "" : String.valueOf(f.getText()).trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    public boolean setField(String label, String value) {
        WebElement f = fieldByLabel(label);
        if (f == null) return false;
        try {
            f.click();
            f.clear();
            f.sendKeys(value);
            hideKeyboard();
            return true;
        } catch (WebDriverException e) {
            return false;
        }
    }

    /**
     * Fills the Edit Details fields that are required (starred) and still empty, as the web kit's SA-20 does: a new artiste's
     * record has no address, nationality or tax details (24 Nov, ASA-20: "Save changes" stayed on the form). Text fields get
     * test values; pickers ("Select …") get United Kingdom for a country, else their first option. Returns what it filled.
     */
    public List<String> fillRequiredProfile() {
        return fillRequiredProfile("");
    }

    /**
     * As above; {@code fullName} (the phone user's own name) fills FIRST NAME / LAST NAME when they're empty (25 Nov r14, the
     * save screenshot: "First name is required." — the artiste record had none).
     */
    public List<String> fillRequiredProfile(String fullName) {
        List<String> out = new ArrayList<>();
        String nm = fullName == null ? "" : fullName.trim();
        String firstName = nm.isEmpty() ? "e2e" : nm.split("\\s+")[0];
        String lastName = nm.contains(" ") ? nm.substring(nm.indexOf(' ') + 1).trim() : "Artiste";
        fillTexts(new String[][]{{"FIRST NAME", firstName}, {"LAST NAME", lastName}}, out);
        String[][] text = {
                {"EMAIL ADDRESS", "e2e-android-artiste@example.com"}, {"ADDRESS LINE 1", "1 e2e Street"}, {"CITY", "London"},
                {"STATE / COUNTY", "Greater London"}, {"POSTCODE", "SW1A 1AA"}, {"NATIONAL INSURANCE", "QQ123456C"},
                {"NI NUMBER", "QQ123456C"}, {"ID / TAX NUMBER", "QQ123456C"}, {"TAX CODE", "1257L"},
                // The bank card's starred fields, with the web kit's test values (ad-dashboard/ad-form.js FILL).
                {"BANK NAME", "e2e Bank"}, {"ACCOUNT HOLDER NAME", "e2e Artiste"}, {"ACCOUNT NUMBER", "12345678"},
                {"SORT CODE", "20-48-91"}};
        fillTexts(text, out);
        // DOCUMENT TYPE (identity document) is required too (SaEditProfileFragment.firstError: "Identity document type is
        // required."); Passport, as the web kit's ad-form.js PICK.
        for (String label : new String[]{"NATIONALITY / RESIDENCE", "ID / TAX DOCUMENT TYPE", "STARTER DECLARATION", "DOCUMENT TYPE"}) {
            String picked = pickRequired(label);
            if (!picked.isEmpty()) out.add(label + " → " + picked);
        }
        String dob = pickDateOfBirth();
        if (!dob.isEmpty()) out.add("DATE OF BIRTH → " + dob);
        // A pick can reveal a field: "UK — National Insurance Number" adds NATIONAL INSURANCE NUMBER (24 Nov r9: it was
        // left empty and Save changes stayed on the form). So the text fields are gone through again.
        fillTexts(text, out);
        return out;
    }

    /**
     * "Date of birth *" still on "Select date…" (SaEditProfileFragment.firstError checks it third: "Date of birth is
     * required."; 24 Nov r11 ASA-20 stayed on the form with everything else filled): the date dialog → the year header →
     * 1990 (the web kit's ad-form.js value is 1990-01-01) → OK. "" when the row already holds a date.
     */
    private String pickDateOfBirth() {
        try {
            driver.findElement(AppiumBy.androidUIAutomator(
                    "new UiScrollable(new UiSelector().scrollable(true)).scrollIntoView(new UiSelector().textMatches(\"(?i)date of birth.*\"))"));
        } catch (WebDriverException ignored) {
        }
        List<WebElement> sel = driver.findElements(By.xpath("//*[starts-with(@text,'Date of birth') or starts-with(@text,'DATE OF BIRTH')]"
                + "/following::*[@text='Select date…' or @text='Select date...'][1]"));
        if (sel.isEmpty()) return "";
        try {
            sel.get(0).click();
            pause(1500);
            String year = "today's year";
            List<WebElement> header = driver.findElements(By.id("android:id/date_picker_header_year"));
            if (!header.isEmpty()) {
                header.get(0).click();
                pause(800);
                try {
                    driver.findElement(AppiumBy.androidUIAutomator(
                            "new UiScrollable(new UiSelector().scrollable(true)).setMaxSearchSwipes(30).scrollIntoView(new UiSelector().text(\"1990\"))")).click();
                    year = "1990";
                    pause(800);
                } catch (WebDriverException ignored) {
                }
            }
            List<WebElement> ok = driver.findElements(By.id("android:id/button1"));
            if (ok.isEmpty()) {
                back();
                return "";
            }
            ok.get(0).click();
            pause(800);
            return year;
        } catch (WebDriverException e) {
            return "";
        }
    }

    private void fillTexts(String[][] text, List<String> out) {
        for (String[] t : text) {
            if (out.contains(t[0])) continue;
            WebElement f = fieldByLabel(t[0]);
            if (f == null || !emptyField(f)) continue;
            try {
                f.click();
                f.clear();
                f.sendKeys(t[1]);
                hideKeyboard();
                out.add(t[0]);
            } catch (WebDriverException ignored) {
            }
        }
    }

    private static boolean emptyField(WebElement f) {
        try {
            String t = String.valueOf(f.getText()).trim();
            String hint = String.valueOf(f.getAttribute("hint")).trim();
            return t.isEmpty() || "null".equals(t) || (!hint.isEmpty() && !"null".equals(hint) && t.equals(hint))
                    || t.matches("(?i)select.*…?|street address|artiste@email\\.com");
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** A "Select …" picker after {@code label}: United Kingdom for a country, else the first option. "" when nothing was picked. */
    private String pickRequired(String label) {
        String up = label.toUpperCase();
        try {
            driver.findElement(AppiumBy.androidUIAutomator(
                    "new UiScrollable(new UiSelector().scrollable(true)).scrollIntoView(new UiSelector().textStartsWith(\"" + up + "\"))"));
        } catch (WebDriverException ignored) {
        }
        List<WebElement> sel = driver.findElements(By.xpath("//*[starts-with(@text,'" + up.replace("'", "") + "')]/following::*[starts-with(@text,'Select')][1]"));
        if (sel.isEmpty()) return "";
        try {
            sel.get(0).click();
        } catch (WebDriverException e) {
            return "";
        }
        pause(1500);
        boolean country = label.contains("NATIONALITY");
        try {
            if (country) {
                List<WebElement> search = driver.findElements(By.className("android.widget.EditText"));
                if (!search.isEmpty()) {
                    search.get(search.size() - 1).sendKeys("United Kingdom");
                    pause(1000);
                }
                List<WebElement> uk = driver.findElements(By.xpath("//*[@text='United Kingdom']"));
                if (!uk.isEmpty()) {
                    uk.get(uk.size() - 1).click();
                    pause(800);
                    return "United Kingdom";
                }
            }
            if (label.equals("DOCUMENT TYPE")) {
                List<WebElement> pass = driver.findElements(By.xpath("//*[@text='Passport']"));
                if (!pass.isEmpty()) {
                    pass.get(pass.size() - 1).click();
                    pause(800);
                    return "Passport";
                }
            }
            List<WebElement> opts = driver.findElements(By.xpath("//*[@resource-id='android:id/text1' or @resource-id='android:id/title']"
                    + "[not(starts-with(@text,'Select'))][string-length(@text) > 0]"));
            if (!opts.isEmpty()) {
                String t = opts.get(0).getText();
                opts.get(0).click();
                pause(800);
                return t;
            }
        } catch (WebDriverException ignored) {
        }
        back();
        return "";
    }

    /** "Save changes" → on success the form pops back to Profile. */
    /** The toast "Save changes" raised last: the form's first missing field ("… is required.") or the server's answer. */
    public String lastSaveToast = "";

    public boolean saveProfile() {
        scrollToId("saveBtn");
        lastSaveToast = "";
        if (!tapId("saveBtn")) return false;
        // The toast isn't in the page source on this device (24 Nov r11 / r13: "" each time), so a screenshot is kept from just
        // after the tap: the form's first missing field or the server's answer is in it.
        try {
            pause(700);
            byte[] png = driver.getScreenshotAs(org.openqa.selenium.OutputType.BYTES);
            java.nio.file.Path f = java.nio.file.Paths.get("build", "screenshots", "sa-save-" + System.currentTimeMillis() + ".png");
            java.nio.file.Files.createDirectories(f.getParent());
            java.nio.file.Files.write(f, png);
            System.out.println(">>> evidence: " + f);
        } catch (Exception ignored) {
        }
        long end = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < end && lastSaveToast.isEmpty()) {
            try {
                List<WebElement> t = driver.findElements(By.xpath("//android.widget.Toast"));
                if (!t.isEmpty()) lastSaveToast = String.valueOf(t.get(0).getText());
            } catch (WebDriverException ignored) {
            }
            if (lastSaveToast.isEmpty()) pause(250);
        }
        return waitToolbarTitle("PROFILE", Duration.ofSeconds(20));
    }

    // ---------------- 22 Nov: Productions only this project; Pay History vs vouchers ----------------

    /** Texts of {@code id} collected while scrolling down (deduped, in order), then back to the top. */
    public List<String> textsScrolled(String id, int swipes) {
        List<String> seen = new ArrayList<>();
        for (int i = 0; i <= swipes; i++) {
            int before = seen.size();
            for (String t : texts(id)) if (!seen.contains(t)) seen.add(t);
            if (i > 0 && seen.size() == before) break;
            if (i < swipes) swipeUp();
        }
        scrollToTop();
        return seen;
    }

    /**
     * Productions: the title of each production card — the text left of its "Active" pill (code-built
     * header, ProductionsFragment.kt productionCard: project name, else the session project, else
     * "Current Production"). Collected while scrolling.
     */
    public List<String> productionTitles() {
        List<String> out = new ArrayList<>();
        waitNoSpinner(Duration.ofSeconds(20));
        for (int i = 0; i < 5; i++) {
            int before = out.size();
            try {
                for (WebElement t : driver.findElements(By.xpath("//*[@text='Active']/preceding-sibling::*[1]"))) {
                    String s = String.valueOf(t.getText()).trim();
                    if (!s.isEmpty() && !out.contains(s)) out.add(s);
                }
            } catch (WebDriverException ignored) {
            }
            if (i > 0 && out.size() == before) break;
            swipeUp();
        }
        scrollToTop();
        return out;
    }

    /** How many "View vouchers" buttons (one per production card) show at once, the most seen while scrolling. */
    public int productionCardCount() {
        int most = 0;
        for (int i = 0; i < 4; i++) {
            try {
                most = Math.max(most, driver.findElements(text("View vouchers")).size());
            } catch (WebDriverException ignored) {
            }
            swipeUp();
        }
        scrollToTop();
        return most;
    }
}
