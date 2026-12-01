package com.zillit.automation.core;

import com.zillit.automation.pages.ProjectListPage;
import com.zillit.automation.pages.SettingsPage;
import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.By;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * One device in a role slot of a module suite (user1 / user2 / user3), with the
 * helpers every module needs: get into the QA project, read who is logged in,
 * clear permission prompts, and unwind back to the bottom navigation.
 *
 * user1 wraps {@link BaseTest}'s own driver; other slots get their own Appium
 * session on the device named by {@code zillit.<slot>.udid}.
 */
public final class Phone {

    public final String slot;
    public final String udid;
    public final AndroidDriver driver;
    private final String pkg;
    private DeviceUser who;
    /** The project tiles seen when {@link #enterProject} didn't find the project (for the failure message). */
    public List<String> lastProjectTiles = List.of();

    Phone(String slot, String udid, AndroidDriver driver) {
        this.slot = slot;
        this.udid = udid;
        this.driver = driver;
        this.pkg = DriverFactory.appPackageOf(driver);
    }

    /**
     * A locked phone or Zillit app on this device: asks the person (QA Agents, or the terminal) to unlock it and
     * waits ({@link AppLock}). True when something was locked.
     */
    public boolean waitIfLocked() {
        return AppLock.waitIfLocked(driver, slot);
    }

    /**
     * Reads who is logged in again, after a web admin changed this user's department / designation. The app picks a
     * profile change up on a restart, so it relaunches into {@code project} first. Returns the new reading (null when it
     * can't be read).
     */
    public DeviceUser refreshIdentity(String project) {
        who = null;
        relaunch();
        enterProject(project, Duration.ofSeconds(90));
        return readIdentity();
    }

    /** Who is logged in here (read once from Settings; null until {@link #readIdentity()}). */
    public DeviceUser who() {
        return who;
    }

    private By id(String id) {
        return AppiumBy.id(pkg + ":id/" + id);
    }

    private boolean present(By by) {
        try {
            return !driver.findElements(by).isEmpty();
        } catch (WebDriverException e) {
            return false;
        }
    }

    private boolean clickIfPresent(By by) {
        try {
            List<WebElement> els = driver.findElements(by);
            if (!els.isEmpty() && els.get(0).isDisplayed()) {
                els.get(0).click();
                return true;
            }
        } catch (WebDriverException ignored) {
        }
        return false;
    }

    /**
     * Same prompts BaseTest clears: a locked phone or app lock first ({@link AppLock}: the person is asked to
     * unlock it, and the run waits), then the in-app notification sheet, system grants, location accuracy.
     */
    public boolean dismissPermissionPrompts() {
        boolean unlocked = AppLock.waitIfLocked(driver, slot);
        // A stray tap on Settings → "Leave This Project": close it with No, never Yes (LeaveGuard).
        unlocked |= LeaveGuard.dismiss(driver);
        // First-run dialogs (Tutorial, "Incoming calls may not ring"): declined, never accepted (FirstRunGuard).
        unlocked |= FirstRunGuard.dismiss(driver);
        By inAppContinue = id("tvContinue");
        By systemAllow = AppiumBy.androidUIAutomator(
                "new UiSelector().textMatches(\"(?i)(allow all.*|allow|while using the app|"
                        + "allow only while using the app|only this time)\")");
        By noThanks = AppiumBy.androidUIAutomator(
                "new UiSelector().textMatches(\"(?i)(no thanks|not now|skip)\")");
        boolean any = false;
        for (int i = 0; i < 10; i++) {
            if (clickIfPresent(inAppContinue) || clickIfPresent(systemAllow) || clickIfPresent(noThanks)) {
                any = true;
                pause(500);
                continue;
            }
            break;
        }
        return any || unlocked;
    }

    public boolean onBottomNav() {
        return present(id("bottomNavigation"));
    }

    /** The project name in the bottom-nav toolbar, or "". */
    public String currentProject() {
        try {
            List<WebElement> els = driver.findElements(id("tvProjectName"));
            return els.isEmpty() ? "" : String.valueOf(els.get(0).getText()).trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    /**
     * Gets this device into {@code project} (QA rule: "Account Hub Test" only):
     * picks it on the Project List, or switches via "Change Project" when another
     * project is open. Returns false when it can't; throws only when the phone or the app
     * stayed locked and nobody answered ({@link AppLock}, 15 minutes).
     */
    public boolean enterProject(String project, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        long nextBack = System.currentTimeMillis() + 8000;
        long noActivateUntil = 0;
        boolean switched = false;
        long emptyListSince = 0;
        while (System.currentTimeMillis() < deadline) {
            // A locked phone, or the app's lock (a system window: foreground reads com.android.systemui): ask the
            // person and wait, before re-activating the app or pressing back, either of which would cancel it.
            if (AppLock.waitIfLocked(driver, slot)) {
                // Just unlocked: don't re-open Zillit while the system prompt closes (that restarts Splash, which locks
                // again — A001T, 24 Nov); let it settle for 15 s.
                noActivateUntil = System.currentTimeMillis() + 15_000;
                nextBack = Math.max(nextBack, noActivateUntil);
                continue;
            }
            String cur = safePackage();
            if (cur != null && !pkg.equals(cur) && System.currentTimeMillis() > noActivateUntil) {
                activate();
                pause(2000);
            }
            dismissPermissionPrompts();
            clickIfPresent(AppiumBy.androidUIAutomator("new UiSelector().textMatches(\"(?i)ok\")"));
            if (present(id("projectListRecyclerView"))) {
                ProjectListPage list = new ProjectListPage(driver);
                try {
                    if (list.isSearchVisible()) list.search(project);
                } catch (WebDriverException ignored) {
                }
                // Exactly this project (QA rule: "Account Hub Test" only), never one that merely contains its name.
                if (list.tapProjectExact(project)) {
                    pause(4000);
                    continue;
                }
                // The project isn't in this account's list: say what it lists (e.g. only "ZL Account Hub Test - Admin").
                lastProjectTiles = list.projectTiles();
                if (lastProjectTiles.isEmpty() && emptyListSince == 0) emptyListSince = System.currentTimeMillis();
                if (lastProjectTiles.isEmpty() && System.currentTimeMillis() - emptyListSince < 20_000) {
                    // An empty list is one still loading (25 Nov 00:56, the Samsung: "it lists []" while logged in and fine).
                    pause(1500);
                    continue;
                }
                System.out.println(">>> " + slot + ": no project \"" + project + "\" on " + udid + "'s project list; it lists " + lastProjectTiles);
                return false;
            }
            if (onBottomNav()) {
                String name = currentProject();
                if (name.trim().equalsIgnoreCase(project.trim())) {
                    return true;
                }
                if (!name.isEmpty() && !switched) {
                    System.out.println(">>> " + slot + ": project '" + name + "' open — switching to '" + project + "'");
                    clickIfPresent(id("projectContainer"));
                    switched = true;
                    pause(2500);
                    continue;
                }
            }
            if (pkg.equals(cur) && System.currentTimeMillis() > nextBack) {
                try {
                    driver.navigate().back();
                } catch (WebDriverException ignored) {
                }
                nextBack = System.currentTimeMillis() + 2500;
            }
            pause(800);
        }
        return false;
    }

    /** Reads who is logged in (Settings header) and remembers it for the run. */
    public DeviceUser readIdentity() {
        if (who != null) return who;
        SettingsPage s = new SettingsPage(driver);
        if (!s.openSettingsTab() || !s.isLoaded(Duration.ofSeconds(15))) return null;
        String name = s.userName();
        if (name.isBlank()) return null;
        who = new DeviceUser(slot, udid, name, s.designation(), s.isAdmin());
        return who;
    }

    /** An "unsaved changes" prompt's way out without saving (Back from a form). Never the leave-project dialog (No/Yes). */
    private static final By DISCARD = AppiumBy.androidUIAutomator(
            "new UiSelector().textMatches(\"(?i)(discard|discard changes|don't save|do not save|leave|exit|yes, discard|yes, leave)\")");

    /**
     * Unwinds to the bottom navigation WITHOUT relaunching when it can (a relaunch shows Zillit's lock, which a person
     * has to clear — 23 Nov runs were mostly that wait): Back up to 6 times, closing an "unsaved changes" prompt with
     * its discard button; from the project list, re-enters the project; relaunches only when none of that works.
     */
    /**
     * Wakes the screen (a no-op when it is on). 25 Nov 04:00–05:00: the Samsung, off its charger, turned its screen off
     * 30 s after the last command, and Time Card Completer / Review failed "user2: couldn't open the Tools tab".
     */
    public void wake() {
        try {
            driver.pressKey(new io.appium.java_client.android.nativekey.KeyEvent(io.appium.java_client.android.nativekey.AndroidKey.WAKEUP));
        } catch (WebDriverException ignored) {
        }
    }

    public boolean goHome(String project) {
        wake();
        // Coming back to this device (e.g. after web steps): it may have locked meanwhile.
        waitIfLocked();
        for (int i = 0; i < 6 && !onBottomNav(); i++) {
            if (present(id("projectListRecyclerView"))) break; // the project list: enterProject below
            try {
                driver.navigate().back();
            } catch (WebDriverException ignored) {
            }
            pause(700);
            dismissPermissionPrompts(); // includes LeaveGuard: "leave the project?" is closed with No
            if (clickIfPresent(DISCARD)) pause(700);
        }
        if (onBottomNav() && currentProject().equalsIgnoreCase(project.trim())) return true;
        if (present(id("projectListRecyclerView")) || onBottomNav()) {
            if (enterProject(project, Duration.ofSeconds(60))) return true;
        }
        relaunch();
        return enterProject(project, Duration.ofSeconds(90));
    }

    public void relaunch() {
        try {
            driver.executeScript("mobile: terminateApp", Map.of("appId", pkg));
        } catch (WebDriverException ignored) {
        }
        activate();
        pause(3000);
        // A fresh start goes through Splash, which shows the app's lock.
        AppLock.waitIfLocked(driver, slot);
    }

    /**
     * Brings Zillit back when another app has the screen (24 Nov r10, APO-08: the Nothing phone was on its Messages app,
     * opened from a heads-up notification over the tabs). Returns what was in front when it had to switch, else null.
     */
    public String foreground() {
        String now = safePackage();
        if (now == null || now.equals(pkg)) return null;
        activate();
        pause(2500);
        FirstRunGuard.dismiss(driver);
        return now;
    }

    private void activate() {
        try {
            driver.executeScript("mobile: activateApp", Map.of("appId", pkg));
        } catch (WebDriverException ignored) {
        }
    }

    private String safePackage() {
        try {
            return driver.getCurrentPackage();
        } catch (WebDriverException e) {
            return null;
        }
    }

    /** Best-effort screenshot under build/screenshots (failure diagnostics for non-primary slots). */
    void screenshot(String base) {
        try {
            Path dir = Paths.get("build", "screenshots");
            Files.createDirectories(dir);
            Files.write(dir.resolve(base + ".png"), driver.getScreenshotAs(OutputType.BYTES));
        } catch (Exception ignored) {
        }
    }

    void quit() {
        try {
            driver.quit();
        } catch (WebDriverException ignored) {
        }
    }

    static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
