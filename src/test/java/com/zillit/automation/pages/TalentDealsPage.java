package com.zillit.automation.pages;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.By;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.Rectangle;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Tools → TALENT DEALS (its own Tools row, {@code talent_deals_tool}). Code survey of
 * origin/development, 21 Nov 2026 (android-map-deal-memo-talent.md part B).
 *
 * <p>Every body view is built in code with NO ids — only the shell has {@code fab} ("Add
 * contract"), {@code dock}, {@code progress}, {@code refresh}. So everything is found by text:
 * <ul>
 *   <li>List: heading "Talent Deals", a search EditText ("Search name, reference, contract"),
 *       chips "All  n" / "Director  n" / "Cast  n" / "Producer  n" / "Others  n" (two spaces), a
 *       caption "N CONTRACTS", rows (name, role tag, file name or "Contract not uploaded", fee,
 *       "Weekly · N tranches").</li>
 *   <li>Role picker sheet "Pick one" (Director / Cast / Producer / Add → "Name the role"), its
 *       "Continue" disabled until a role is picked.</li>
 *   <li>Form "NEW CONTRACT" / "EDIT CONTRACT": captions (required ones end " *") above their
 *       fields, MaterialCheckBox rows "Click here if …", picker fields ("Select the territory",
 *       "Select union…", currency "Select"), option sheets ({@code etSearch} + {@code recyclerOptions}),
 *       tranche / expense sheets, the totals panel ("Tax due", "Cost to production", "Net to
 *       talent"), dock "Save contract". A file pick goes to the system DocumentsUI picker and
 *       uploads at once.</li>
 *   <li>Contract page: toolbar = the "TC-…" reference; facts (Status Uploaded, Territory, Union,
 *       Payment, Covers, Weekly basis …); dock "Edit contract" / "Delete contract" (Posting only).</li>
 * </ul>
 * Money carries invisible bidi isolates (U+2066–U+2069) round the symbol: {@link #money} strips them.
 * Toasts ("Contract added", "Contract deleted") are not readable on Android 12+; the cases
 * assert on the list / page instead.
 */
public class TalentDealsPage extends IdScreenPage {

    public static final String[] TOOL_NAMES = {"Talent Deals", "Talent Deal"};
    public static final String SEARCH_HINT = "Search name, reference, contract";
    public static final String NO_MATCH = "No talents match that search.";
    public static final String NO_CONTRACTS = "No contracts yet. Add one to get started.";
    public static final List<String> FORM_ERRORS = List.of("Enter a name", "Attach the contract", "Enter the fee",
            "Select the territory", "Select the union", "Select the currency", "Choose escrowed or first day payment",
            "Choose what the payment covers", "Enter the withholding", "Enter the authorised rate",
            "Allocate the whole fee across the tranches");

    public TalentDealsPage(AndroidDriver driver) {
        super(driver);
    }

    // ------------------------------------------------------------ list

    /** The list is up: "TALENT DEALS", loader gone, a caption / empty text. */
    public boolean waitList(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (toolbarTitle().equalsIgnoreCase("TALENT DEALS") && el("progress") == null
                    && (!caption().isEmpty() || present(text(NO_CONTRACTS), Duration.ZERO) || present(text("Try again"), Duration.ZERO))) {
                pause(600);
                return true;
            }
            pause(500);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** "N CONTRACTS" (shown in capitals), or "". */
    public String caption() {
        return firstTextMatching("(?i)^\\d+ contracts?$");
    }

    /** The role filter chips ("All  n" …). */
    public List<String> chips() {
        List<String> out = new ArrayList<>();
        try {
            for (WebElement e : driver.findElements(textMatches("^(All|Director|Cast|Producer|Others) {2}\\d+$"))) {
                out.add(String.valueOf(e.getText()));
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    public boolean addContractShown() {
        return el("fab") != null;
    }

    /** Waits for the "Add contract" FAB to show (rights reach the app over the socket). */
    public boolean waitAddContract(boolean shown, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (addContractShown() == shown) return true;
            pause(700);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    private WebElement searchBox() {
        try {
            List<WebElement> els = driver.findElements(By.className("android.widget.EditText"));
            return els.isEmpty() ? null : els.get(0);
        } catch (WebDriverException e) {
            return null;
        }
    }

    public String searchHint() {
        WebElement s = searchBox();
        try {
            return s == null ? "" : String.valueOf(s.getAttribute("hint"));
        } catch (WebDriverException e) {
            return "";
        }
    }

    /** Types into the list's search box ("" clears it). */
    public void search(String q) {
        scrollToTop();
        WebElement s = searchBox();
        if (s == null) return;
        try {
            s.click();
            s.clear();
            if (!q.isEmpty()) s.sendKeys(q);
        } catch (WebDriverException ignored) {
        }
        hideKeyboard();
        pause(900);
    }

    /** Is a row with this exact name listed (scrolling down the list)? */
    public boolean listed(String name, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (present(text(name), Duration.ZERO)) return true;
            pause(700);
        } while (System.currentTimeMillis() < deadline);
        return scrollToText(name);
    }

    /** Waits until no row with this name is on the (filtered) list. */
    public boolean waitGone(String name, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (!present(text(name), Duration.ZERO)) return true;
            pause(800);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** The texts of the row whose name is {@code name} (role tag, file, fee, "Weekly · …"), money normalised. */
    public List<String> rowTexts(String name) {
        List<String> out = new ArrayList<>();
        try {
            List<WebElement> rows = driver.findElements(By.xpath("//android.widget.LinearLayout[@clickable='true'][.//android.widget.TextView[@text="
                    + DealMemoPage.xq(name) + "]]"));
            if (rows.isEmpty()) return out;
            WebElement row = rows.get(rows.size() - 1); // the innermost clickable row
            for (WebElement t : row.findElements(By.className("android.widget.TextView"))) {
                String s = plain(t.getText());
                if (!s.isBlank()) out.add(s);
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    /** Opens the row named {@code name} and waits for the contract page. */
    public boolean openRow(String name) {
        if (!listed(name, Duration.ofSeconds(5)) || !tapText(name)) return false;
        return waitContractPage(Duration.ofSeconds(20));
    }

    // ------------------------------------------------------------ role picker

    public boolean openRolePicker() {
        return tapId("fab") && hasText("Pick one", Duration.ofSeconds(6));
    }

    /** "Continue"'s own enabled flag (a TextView, alpha 0.45 + disabled until a role is set). */
    public boolean continueEnabled() {
        try {
            List<WebElement> els = driver.findElements(text("Continue"));
            return !els.isEmpty() && Boolean.parseBoolean(els.get(0).getAttribute("enabled"));
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** "Add" → the free-text role field ("Name the role"). */
    public boolean tapAddOwnRole() {
        return tapText("Add") && present(AppiumBy.androidUIAutomator(
                "new UiSelector().className(\"android.widget.EditText\").textContains(\"Name the role\")"), Duration.ofSeconds(4));
    }

    /** Picks a role in the open "Pick one" sheet → Continue → the form. */
    public boolean pickRole(String role) {
        if (!tapText(role)) return false;
        if (!tapText("Continue")) return false;
        return waitForm(Duration.ofSeconds(20));
    }

    /** "Add contract" → "Pick one" → role → Continue → "NEW CONTRACT". */
    public boolean startContract(String role) {
        return openRolePicker() && pickRole(role);
    }

    // ------------------------------------------------------------ form

    public boolean waitForm(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            String t = toolbarTitle();
            if ((t.equalsIgnoreCase("NEW CONTRACT") || t.equalsIgnoreCase("EDIT CONTRACT")) && el("progress") == null
                    && present(text("Save contract"), Duration.ZERO)) {
                pause(800);
                return true;
            }
            pause(500);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    public boolean onForm() {
        String t = toolbarTitle();
        return t.equalsIgnoreCase("NEW CONTRACT") || t.equalsIgnoreCase("EDIT CONTRACT");
    }

    /**
     * The EditText under a caption (exact caption text, e.g. "Total fee *", "Rate % *"). The form
     * scrolls to find it; a sheet never does ({@code scroll} false: a swipe down would close it).
     */
    private WebElement fieldUnder(String caption, boolean scroll) {
        String x = "//android.widget.TextView[@text=" + DealMemoPage.xq(caption) + "]/following::android.widget.EditText[1]";
        for (int i = 0; i < (scroll ? 8 : 3); i++) {
            try {
                List<WebElement> els = driver.findElements(By.xpath(x));
                if (!els.isEmpty()) return els.get(0);
            } catch (WebDriverException ignored) {
            }
            if (!scroll) pause(700);
            else if (i == 0) scrollToTop();
            else swipeUp();
        }
        return null;
    }

    /** The EditText under the first caption starting with {@code prefix} (e.g. "Amount ("); scrolls only on the form. */
    private WebElement fieldUnderPrefix(String prefix, boolean scroll) {
        String x = "//android.widget.TextView[starts-with(@text," + DealMemoPage.xq(prefix) + ")]/following::android.widget.EditText[1]";
        for (int i = 0; i < (scroll ? 8 : 3); i++) {
            try {
                List<WebElement> els = driver.findElements(By.xpath(x));
                if (!els.isEmpty()) return els.get(0);
            } catch (WebDriverException ignored) {
            }
            if (!scroll) pause(700);
            else if (i == 0) scrollToTop();
            else swipeUp();
        }
        return null;
    }

    private boolean typeInto(WebElement f, String value) {
        if (f == null) return false;
        try {
            f.click();
            f.clear();
            if (!value.isEmpty()) f.sendKeys(value);
            hideKeyboard();
            pause(700);
            return true;
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** Types into the field under a caption ("Name *", "Total fee *", "Rate % *", "Authorised rate % *", "Weeks" …). */
    public boolean typeUnder(String caption, String value) {
        return typeInto(fieldUnder(caption, true), value);
    }

    /** Same, in an open sheet (tranche / expense): never scrolls. */
    public boolean typeUnderInSheet(String caption, String value) {
        return typeInto(fieldUnder(caption, false), value);
    }

    /** Types into the form field under the first caption starting with {@code prefix} ("Amount (" …). */
    public boolean typeUnderPrefix(String prefix, String value) {
        return typeInto(fieldUnderPrefix(prefix, true), value);
    }

    public String fieldText(String caption) {
        WebElement f = fieldUnder(caption, true);
        try {
            return f == null ? "" : String.valueOf(f.getText());
        } catch (WebDriverException e) {
            return "";
        }
    }

    /** A "Click here if …" checkbox's state (null when not on the form). */
    public Boolean ticked(String label) {
        if (!scrollToText(label)) return null;
        try {
            List<WebElement> els = driver.findElements(text(label));
            return els.isEmpty() ? null : Boolean.parseBoolean(els.get(0).getAttribute("checked"));
        } catch (WebDriverException e) {
            return null;
        }
    }

    /** Sets a checkbox row to {@code on} (re-finding it: the form rebuilds after every tick). */
    public boolean setTick(String label, boolean on) {
        Boolean now = ticked(label);
        if (now == null) return false;
        if (now != on) {
            tapText(label);
            pause(900);
        }
        Boolean after = ticked(label);
        return after != null && after == on;
    }

    /** A picker field (by its current text / placeholder) → its option sheet → the option containing {@code option}. */
    public boolean pick(String fieldText, String option) {
        if (!scrollToText(fieldText) || !tapText(fieldText)) return false;
        return chooseOption(option);
    }

    /** In an open option sheet ({@code recyclerOptions}): search when it has a box, then tap the option. */
    public boolean chooseOption(String option) {
        if (!present(byId("recyclerOptions"), Duration.ofSeconds(8))) return false;
        if (el("etSearch") != null) {
            typeIn("etSearch", option);
        }
        By row = AppiumBy.androidUIAutomator("new UiSelector().className(\"android.widget.TextView\").textContains(\"" + q(option) + "\")");
        for (int i = 0; i < 6; i++) {
            if (tap(row, Duration.ofSeconds(1))) {
                pause(900);
                return true;
            }
            swipeUp();
        }
        back();
        return false;
    }

    /** The currency field's text ("Select" when blank, else "£  GBP"). */
    public String currencyText() {
        String x = "//android.widget.TextView[@text='Currency *']/following-sibling::android.widget.TextView[1]";
        for (int i = 0; i < 4; i++) {
            try {
                List<WebElement> els = driver.findElements(By.xpath(x));
                if (!els.isEmpty()) return plain(els.get(0).getText());
            } catch (WebDriverException ignored) {
            }
            swipeUp();
        }
        return "";
    }

    /** Picks {@code code} as the currency when the field is blank ("Select"). Returns the field's text after. */
    public String ensureCurrency(String code) {
        String now = currencyText();
        if (now.equals("Select") || now.isEmpty()) {
            if (scrollToText("Select")) {
                tapText("Select");
                chooseOption(code);
            }
        }
        return currencyText();
    }

    /**
     * "Save contract": "closed" when the form left, else the alert ("N fields need attention"), or what the app said.
     * TalentContractFormActivity.save shows field errors with the alert and scrolls to the first bad field, so the alert
     * can sit out of view; a server refusal comes only as a toast. 24 Nov, ATD-03 / ATD-05: "still on the form after
     * 60 s" with neither read. So it waits while the form is busy, then scrolls for the alert and reports the toast.
     */
    public String save() {
        hideKeyboard();
        logcat("-c"); // so the dump after a failed save holds only this save's requests
        if (!tapText("Save contract")) return "no \"Save contract\": " + describeScreen();
        // Evidence: the screen a moment after the tap (a brief toast or banner the text reads can miss; 24 Nov, ATD-05).
        pause(1200);
        evidence("talent-save");
        long deadline = System.currentTimeMillis() + 60_000;
        long idleSince = 0;
        String toast = "";
        while (System.currentTimeMillis() < deadline) {
            if (!onForm() && !toolbarTitle().isEmpty()) return "closed";
            String a = attention();
            if (!a.isEmpty() && el("progress") == null) return a;
            String t = toastText();
            if (!t.isEmpty()) toast = t;
            if (el("progress") == null) {
                if (idleSince == 0) idleSince = System.currentTimeMillis();
                else if (System.currentTimeMillis() - idleSince > 6_000) break; // not saving, not closed: look around
            } else {
                idleSince = 0;
            }
            pause(800);
        }
        if (!onForm() && !toolbarTitle().isEmpty()) return "closed";
        scrollToTop();
        String a = attention();
        for (int i = 0; i < 10 && a.isEmpty(); i++) {
            swipeUp();
            a = attention();
        }
        if (!a.isEmpty()) return a;
        return "still on the form, " + (toast.isEmpty() ? "no alert and no message" : "the app said \"" + toast + "\"") + "; "
                + saveRequests() + ": " + describeScreen();
    }

    /**
     * What the app sent and got back for the save (logcat: OkHttp / Retrofit lines and the app's talent logs), written to
     * build/screenshots/talent-save-logcat-{time}.txt. A 4xx naming a field = a field the script left out; no request at
     * all = a client-side block the screen doesn't show (an app finding). Returns a one-line summary.
     */
    public String saveRequests() {
        String dump = logcat("-d", "-v", "brief", "-t", "4000");
        List<String> lines = new ArrayList<>();
        for (String l : dump.split("\n")) {
            if (l.matches("(?i).*(okhttp|retrofit|talent|--> (post|put|patch)|<-- \\d{3}|\"errors\"|\"message\").*")) lines.add(l.trim());
        }
        try {
            Path f = Paths.get("build", "screenshots", "talent-save-logcat-" + System.currentTimeMillis() + ".txt");
            Files.createDirectories(f.getParent());
            Files.writeString(f, String.join("\n", lines));
            System.out.println(">>> save requests (" + lines.size() + " lines): " + f);
        } catch (IOException ignored) {
        }
        List<String> http = lines.stream().filter(l -> l.matches("(?i).*(--> (post|put|patch)|<-- \\d{3}).*")).toList();
        List<String> body = lines.stream().filter(l -> l.matches("(?i).*(\"errors\"|\"message\").*")).limit(3).toList();
        if (http.isEmpty()) return "logcat: no save request was sent (" + lines.size() + " talent / HTTP lines)";
        return "logcat: " + String.join(" | ", http.subList(Math.max(0, http.size() - 4), http.size()))
                + (body.isEmpty() ? "" : " · " + String.join(" | ", body)).replaceAll("\\s+", " ");
    }

    /** {@code adb -s <this phone> logcat <args>}; its output ("" on failure). Reads the output before waiting (a big dump). */
    private String logcat(String... args) {
        String adb = Paths.get(System.getProperty("user.home"), "Library", "Android", "sdk", "platform-tools", "adb").toString();
        List<String> cmd = new ArrayList<>(List.of(adb));
        Object udid = driver.getCapabilities().getCapability("udid");
        if (udid == null) udid = driver.getCapabilities().getCapability("deviceUDID");
        if (udid != null && !String.valueOf(udid).isBlank()) cmd.addAll(List.of("-s", String.valueOf(udid)));
        cmd.add("logcat");
        cmd.addAll(List.of(args));
        try {
            Process pr = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            String out = new String(pr.getInputStream().readAllBytes());
            pr.waitFor(30, TimeUnit.SECONDS);
            return out;
        } catch (IOException e) {
            return "";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        }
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

    /** A screenshot to build/screenshots/{name}-{time}.png (evidence for a failure message); the path, or "". */
    public String evidence(String name) {
        try {
            java.io.File src = ((org.openqa.selenium.TakesScreenshot) driver).getScreenshotAs(org.openqa.selenium.OutputType.FILE);
            java.nio.file.Path dst = java.nio.file.Paths.get("build", "screenshots", name + "-" + System.currentTimeMillis() + ".png");
            java.nio.file.Files.createDirectories(dst.getParent());
            java.nio.file.Files.copy(src.toPath(), dst, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            System.out.println(">>> evidence: " + dst);
            return dst.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** "1 field needs attention" / "N fields need attention", or "". */
    public String attention() {
        return firstTextMatching("^\\d+ fields? needs? attention$");
    }

    /** The field messages the form shows now (scrolled top → bottom). */
    public List<String> errorsShown() {
        evidence("talent-errors");
        // The focused Name box keeps the keyboard up over half the form, so the scroll below never reached the other
        // messages (24 Nov, ATD-03: "6 fields need attention" and only "Enter a name" read).
        hideKeyboard();
        scrollToTop();
        LinkedHashSet<String> all = new LinkedHashSet<>(screenTextsScrolled(10));
        // 24 Nov r9: the swipes still read only "Enter a name" while the alert said 6. Every message is a plain TextView
        // under its field (TalentUi.showError), so each one not read yet is scrolled to by its text.
        for (String m : FORM_ERRORS) {
            if (all.contains(m)) continue;
            try {
                List<WebElement> hit = driver.findElements(AppiumBy.androidUIAutomator(
                        "new UiScrollable(new UiSelector().scrollable(true)).setMaxSearchSwipes(12).scrollIntoView(new UiSelector().text(\"" + m + "\"))"));
                if (!hit.isEmpty()) all.add(m);
            } catch (WebDriverException ignored) {
            }
        }
        scrollToTop();
        return FORM_ERRORS.stream().filter(all::contains).toList();
    }

    /** Leaves the form: Back, and "Discard" when "Discard changes?" asks. */
    public boolean leaveDiscarding() {
        hideKeyboard();
        back();
        if (hasText("Discard changes?", Duration.ofSeconds(3))) tapDialogButton("Discard");
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline && onForm()) pause(400);
        return !onForm();
    }

    // ------------------------------------------------------------ contract file (system picker)

    /**
     * Pushes {@code local} to the device's Download folder as {@code remoteName} (kept there) and
     * asks the media store to index it. {@code udid} "default" / blank = the only device.
     */
    public static String pushToDownloads(String udid, Path local, String remoteName) {
        String adb = Paths.get(System.getProperty("user.home"), "Library", "Android", "sdk", "platform-tools", "adb").toString();
        String remote = "/sdcard/Download/" + remoteName;
        List<String> base = new ArrayList<>(List.of(adb));
        if (udid != null && !udid.isBlank() && !"default".equals(udid)) base.addAll(List.of("-s", udid));
        StringBuilder log = new StringBuilder();
        List<String> push = new ArrayList<>(base);
        push.addAll(List.of("push", local.toAbsolutePath().toString(), remote));
        log.append(run(push));
        List<String> scan = new ArrayList<>(base);
        scan.addAll(List.of("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d",
                "file://" + remote.replace(" ", "%20")));
        log.append(run(scan));
        List<String> scan2 = new ArrayList<>(base);
        scan2.addAll(List.of("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"));
        log.append(run(scan2));
        return log.toString();
    }

    private static String run(List<String> cmd) {
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            if (!p.waitFor(60, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return "[timeout " + cmd.get(cmd.size() - 1) + "] ";
            }
            return new String(p.getInputStream().readAllBytes()).trim() + " ";
        } catch (IOException e) {
            return "[" + e.getMessage() + "] ";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "[interrupted] ";
        }
    }

    /** The web kit's dummy contract, or the repo's PDF fixture when the web kit isn't checked out. */
    public static Path contractPdf() {
        Path web = Paths.get(System.getProperty("user.home"), "Documents", "zillit", "zillit_web", "e2e", "talent-deals", "files",
                "e2e talent contract.pdf");
        return Files.exists(web) ? web : Paths.get("src", "test", "resources", "fixtures", "zl_test_doc.pdf");
    }

    /**
     * "Choose contract file" → the system picker → the file whose name contains {@code namePart}
     * (Downloads, else search) → back on the form, uploaded ("Ready"). Returns "" or what stopped it.
     */
    public String pickContractFile(String namePart) {
        if (!scrollToText("Choose contract file") || !tapText("Choose contract file")) return "no \"Choose contract file\"";
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline && !inDocumentsUi()) pause(500);
        if (!inDocumentsUi()) return "the system file picker didn't open (now in " + driver.getCurrentPackage() + ")";
        pause(1500);
        boolean picked = tapFile(namePart);
        if (!picked) {
            // Roots drawer → Downloads.
            if (tap(descMatches("(?i)show roots|open navigation drawer"), Duration.ofSeconds(2))) {
                tap(textMatches("(?i)downloads?"), Duration.ofSeconds(4));
                pause(1500);
                picked = tapFile(namePart);
            }
        }
        if (!picked) {
            if (tap(descMatches("(?i)search"), Duration.ofSeconds(2))) {
                try {
                    List<WebElement> box = driver.findElements(By.className("android.widget.EditText"));
                    if (!box.isEmpty()) {
                        box.get(0).sendKeys(namePart);
                        driver.executeScript("mobile: performEditorAction", java.util.Map.of("action", "search"));
                    }
                } catch (WebDriverException ignored) {
                }
                pause(2500);
                picked = tapFile(namePart);
            }
        }
        if (!picked) {
            String seen = describeScreen();
            back();
            pause(800);
            if (inDocumentsUi()) back();
            return "\"" + namePart + "\" not found in the system picker: " + seen;
        }
        deadline = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < deadline) {
            if (!inDocumentsUi() && onForm() && present(text("Ready"), Duration.ZERO)
                    && !present(text("Uploading…"), Duration.ZERO)) return "";
            pause(1000);
        }
        return "the contract didn't finish uploading (no \"Ready\"): " + describeScreen();
    }

    private boolean inDocumentsUi() {
        try {
            return String.valueOf(driver.getCurrentPackage()).contains("documentsui");
        } catch (WebDriverException e) {
            return false;
        }
    }

    private boolean tapFile(String namePart) {
        try {
            List<WebElement> els = driver.findElements(textContains(namePart));
            for (WebElement e : els) {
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

    // ------------------------------------------------------------ tranches / expenses (sheets)

    /** Taps the LAST node with this exact text (a sheet's button repeats its header). */
    private boolean tapLast(String exact) {
        try {
            List<WebElement> els = driver.findElements(text(exact));
            if (els.isEmpty()) return false;
            els.get(els.size() - 1).click();
            pause(1000);
            return true;
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** An existing tranche row (its label, e.g. "Prep") → "Edit tranche" → Rate % → "Save tranche". */
    public boolean editTranchePct(String label, String pct) {
        if (!scrollToText(label) || !tapText(label)) return false;
        if (!hasText("Edit tranche", Duration.ofSeconds(5))) return false;
        if (!typeUnderInSheet("Rate %", pct)) return false;
        return tapLast("Save tranche") && exactGone("Save tranche", Duration.ofSeconds(4));
    }

    /** Card action "+ Add" → "Add tranche" (next default stage) → Rate % → "Add tranche". */
    public boolean addTranchePct(String pct) {
        if (!scrollToText("+ Add") || !tapText("+ Add")) return false;
        if (!hasText("Add tranche", Duration.ofSeconds(5))) return false;
        if (!typeUnderInSheet("Rate %", pct)) return false;
        return tapLast("Add tranche") && exactGone("Add tranche", Duration.ofSeconds(4));
    }

    /**
     * Fills the open "Add expense" sheet (or opens it with "+ Add expense"): Expense → {@code label},
     * Amount → {@code amount}; when withholding is on, Taxable / Gross up as asked → "Add expense".
     */
    public boolean addExpense(String label, String amount, boolean taxable, boolean grossUp) {
        if (!hasText("Expense", Duration.ofSeconds(1)) || !present(text("Add expense"), Duration.ZERO)) {
            if (!scrollToText("+ Add expense") || !tapText("+ Add expense")) return false;
        }
        if (!hasText("Add expense", Duration.ofSeconds(5))) return false;
        if (!tapText("Select")) return false;
        if (!chooseOption(label)) return false;
        if (!typeInto(fieldUnderPrefix("Amount (", false), amount)) return false;
        if (present(text("Taxable"), Duration.ofMillis(500))) {
            setSheetTick("Taxable", taxable);
            if (taxable) setSheetTick("Gross up", grossUp);
        }
        return tapLast("Add expense") && exactGone("Expense", Duration.ofSeconds(4));
    }

    /** "Click here if expenses are paid alongside the fee" → the "Add expense" sheet opens by itself. */
    public boolean tickExpenses() {
        String label = "Click here if expenses are paid alongside the fee";
        if (!scrollToText(label) || !tapText(label)) return false;
        return hasText("Add expense", Duration.ofSeconds(6));
    }

    private boolean exactGone(String exact, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (!present(text(exact), Duration.ZERO)) return true;
            pause(300);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    private void setSheetTick(String label, boolean on) {
        try {
            List<WebElement> els = driver.findElements(text(label));
            if (els.isEmpty()) return;
            boolean now = Boolean.parseBoolean(els.get(0).getAttribute("checked"));
            if (now != on && Boolean.parseBoolean(els.get(0).getAttribute("enabled"))) {
                els.get(0).click();
                pause(700);
            }
        } catch (WebDriverException ignored) {
        }
    }

    // ------------------------------------------------------------ totals panel

    /** Tax due (null when not shown / not readable), Cost to production, Net to talent. */
    public record Totals(Double tax, Double cost, Double net) {
    }

    public Totals totals() {
        hideKeyboard();
        pause(600);
        scrollToText("Net to talent");
        swipeUp();
        Double cost = money(valueAfter("Cost to production"));
        Double net = money(valueAfter("Net to talent"));
        Double tax = taxDue();
        return new Totals(tax, cost, net);
    }

    private String valueAfter(String label) {
        try {
            List<WebElement> els = driver.findElements(By.xpath("//android.widget.TextView[@text=" + DealMemoPage.xq(label)
                    + "]/following-sibling::android.widget.TextView[1]"));
            return els.isEmpty() ? "" : String.valueOf(els.get(0).getText());
        } catch (WebDriverException e) {
            return "";
        }
    }

    /** The "Tax due" row's last figure (the Tax column; the figure columns scroll sideways). */
    private Double taxDue() {
        if (!scrollToText("Tax due")) return null;
        Double best = rightmostOnRow("Tax due");
        Rectangle label = rectOf(text("Tax due"));
        if (label != null) {
            Dimension s = driver.manage().window().getSize();
            int y = label.getY() + label.getHeight() / 2;
            swipe((int) (s.getWidth() * 0.85), y, (int) (s.getWidth() * 0.40), y);
            Double after = rightmostOnRow("Tax due");
            if (after != null) best = after;
        }
        return best;
    }

    private Double rightmostOnRow(String label) {
        Rectangle l = rectOf(text(label));
        if (l == null) return null;
        int mid = l.getY() + l.getHeight() / 2;
        WebElement best = null;
        int bestX = Integer.MIN_VALUE;
        try {
            for (WebElement e : driver.findElements(By.className("android.widget.TextView"))) {
                Rectangle r = e.getRect();
                if (r.getX() <= l.getX() + l.getWidth() || mid < r.getY() - 6 || mid > r.getY() + r.getHeight() + 6) continue;
                if (money(e.getText()) == null) continue;
                if (r.getX() > bestX) {
                    bestX = r.getX();
                    best = e;
                }
            }
            return best == null ? null : money(best.getText());
        } catch (WebDriverException e) {
            return null;
        }
    }

    /** "⁨£⁩11,950.00" → 11950.0 (null when it holds no figure). */
    public static Double money(String s) {
        String t = plain(s).replaceAll("[^0-9.\\-]", "");
        if (t.isEmpty() || t.equals(".") || t.equals("-")) return null;
        try {
            return Double.parseDouble(t);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Text without the invisible bidi isolates (U+2066–U+2069) the app puts round currency symbols. */
    public static String plain(String s) {
        return s == null ? "" : s.replaceAll("[\\u2066-\\u2069]", "").trim();
    }

    // ------------------------------------------------------------ contract page

    public boolean waitContractPage(Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (el("progress") == null && present(text("Payment Schedule"), Duration.ZERO)) {
                pause(600);
                return true;
            }
            if (el("progress") == null && present(text("Total fee"), Duration.ZERO)) {
                pause(600);
                return true;
            }
            pause(500);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    /** The page's texts top → bottom (money normalised). */
    public List<String> pageTexts() {
        scrollToTop();
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String t : screenTextsScrolled(8)) out.add(plain(t));
        scrollToTop();
        return new ArrayList<>(out);
    }

    public String reference() {
        String t = toolbarTitle();
        return t.matches("(?i)TC-\\d+") ? t.toUpperCase() : "";
    }

    public boolean editShown() {
        return present(text("Edit contract"), Duration.ofSeconds(2));
    }

    public boolean deleteShown() {
        return present(text("Delete contract"), Duration.ofSeconds(1));
    }

    /** "Edit contract" → "EDIT CONTRACT". */
    public boolean openEdit() {
        return tapText("Edit contract") && waitForm(Duration.ofSeconds(25));
    }

    /**
     * "Delete contract" → "Delete contract?" / "{name}'s contract will be removed from Talent Deals."
     * → "Delete" → the page closes. Returns the dialog message, or "" when no dialog came.
     */
    public String deleteContract() {
        if (!tapText("Delete contract")) return "";
        if (!hasText("Delete contract?", Duration.ofSeconds(6))) return "";
        String msg = "";
        try {
            List<WebElement> m = driver.findElements(AppiumBy.id("android:id/message"));
            if (!m.isEmpty()) msg = String.valueOf(m.get(0).getText());
        } catch (WebDriverException ignored) {
        }
        tapDialogButton("Delete");
        long deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline && present(text("Edit contract"), Duration.ZERO)) pause(700);
        return msg.isEmpty() ? "Delete contract?" : msg;
    }

    // ------------------------------------------------------------ helpers

    /** See {@link DealMemoPage#toolRowListed}. */
    public static boolean toolRowListed(AndroidDriver driver) {
        return DealMemoPage.toolRowListed(driver, TOOL_NAMES);
    }

    /** Swipe right-to-left on a row, e.g. to scroll the totals' figure columns. */
    public void swipeLeftAt(int y) {
        Dimension s = driver.manage().window().getSize();
        swipe((int) (s.getWidth() * 0.85), y, (int) (s.getWidth() * 0.35), y);
    }
}
