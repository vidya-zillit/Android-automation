package com.zillit.automation.pages;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.time.Duration;

/**
 * Settings bottom-nav tab (SettingPage, XML). Its header shows WHO is logged in
 * on this device — {@code user_name_settings} (full name) and
 * {@code user_designation_settings} (designation label) — and an
 * {@code adminSettings} button that is only visible to project admins
 * (SettingPage.kt: {@code if (userData?.isAdmin == true)}). An Accounts-department
 * user also gets an "Accounts settings" row. The module suites read identity here
 * instead of hardcoding users.
 */
public class SettingsPage extends BasePage {

    public SettingsPage(AndroidDriver driver) {
        super(driver);
    }

    /**
     * Opens the Settings tab in the bottom navigation. No tap when Settings is already showing: the list keeps its
     * scroll position and its last row, "Leave This Project", sits right above the nav, so a tap that lands while the
     * screen is still settling can open "Are you sure you want to leave the project?" (A001T, 23 Nov). The nav item is
     * tapped only once its position has stopped moving; a leave dialog that comes up anyway is closed with No.
     */
    public boolean openSettingsTab() {
        if (isVisible("user_name_settings", Duration.ofMillis(800))) return true;
        for (int attempt = 0; attempt < 2; attempt++) {
            WebElement item = settingsNavItem();
            if (item == null) return false;
            try {
                org.openqa.selenium.Rectangle before = item.getRect();
                pause(600);
                WebElement again = settingsNavItem();
                if (again == null) return false;
                if (!before.equals(again.getRect())) continue; // still moving: look again
                again.click();
            } catch (WebDriverException e) {
                continue;
            }
            pause(1500);
            if (com.zillit.automation.core.LeaveGuard.dismiss(driver)) continue; // the tap hit "Leave This Project"
            return true;
        }
        return false;
    }

    private WebElement settingsNavItem() {
        try {
            WebElement nav = driver.findElement(byId("bottomNavigation"));
            for (WebElement it : nav.findElements(byId("menuText"))) {
                String t = it.getText();
                if (t != null && t.trim().equalsIgnoreCase("Settings")) return it;
            }
        } catch (WebDriverException ignored) {
        }
        try {
            return driver.findElement(AppiumBy.androidUIAutomator(
                    "new UiSelector().resourceIdMatches(\".*:id/menuText\").textMatches(\"(?i)settings\")"));
        } catch (WebDriverException e) {
            return null;
        }
    }

    public boolean isLoaded(Duration timeout) {
        return isVisible("user_name_settings", timeout);
    }

    public String userName() {
        return textOf("user_name_settings");
    }

    public String designation() {
        return textOf("user_designation_settings");
    }

    /** True when the "Admin settings" button is shown (project admin). */
    public boolean isAdmin() {
        boolean admin = adminSettingsEntry() != null;
        // Back to the top: left at the bottom, "Leave This Project" stays right above the bottom nav (see openSettingsTab).
        try {
            driver.findElement(AppiumBy.androidUIAutomator("new UiScrollable(new UiSelector().scrollable(true)).scrollToBeginning(10)"));
        } catch (WebDriverException ignored) {
        }
        return admin;
    }

    /** Zillit's R.string.admin_settings: the row's title on the Settings list. */
    public static final String ADMIN_SETTINGS = "Admin Settings";

    /**
     * The Admin Settings entry, scrolled into view, or null when it isn't listed (not a project admin). Older builds
     * have a button with id adminSettings. The 24 Nov build (SettingPage.kt) lists every entry as a generic row
     * (commonListItemHolder, title in nameTv), so the row titled "Admin Settings" is matched too.
     */
    public WebElement adminSettingsEntry() {
        scrollToId("adminSettings");
        if (isVisible("adminSettings", Duration.ofMillis(800))) {
            try {
                return driver.findElement(byId("adminSettings"));
            } catch (WebDriverException ignored) {
            }
        }
        String row = "new UiSelector().resourceIdMatches(\".*:id/nameTv\").text(\"" + ADMIN_SETTINGS + "\")";
        try {
            driver.findElement(AppiumBy.androidUIAutomator(
                    "new UiScrollable(new UiSelector().scrollable(true)).scrollIntoView(" + row + ")"));
        } catch (WebDriverException ignored) {
            // Not scrollable, or already on screen: the lookup below decides.
        }
        try {
            java.util.List<WebElement> els = driver.findElements(AppiumBy.androidUIAutomator(row));
            if (els.isEmpty()) {
                els = driver.findElements(AppiumBy.androidUIAutomator("new UiSelector().text(\"" + ADMIN_SETTINGS + "\")"));
            }
            return els.isEmpty() ? null : els.get(0);
        } catch (WebDriverException e) {
            return null;
        }
    }

    /** Taps Admin Settings (whichever form the build lists); false when it isn't listed. */
    public boolean tapAdminSettings() {
        WebElement e = adminSettingsEntry();
        if (e == null) return false;
        try {
            e.click();
            return true;
        } catch (WebDriverException x) {
            return false;
        }
    }

    /** True when the Accounts-department settings row is listed. */
    public boolean hasAccountsSettings() {
        return textShown("Accounts", Duration.ofSeconds(2))
                && (textShown("Account settings", Duration.ofSeconds(1))
                || textShown("Accounts settings", Duration.ofSeconds(1))
                || textShown("Accounts Settings", Duration.ofSeconds(1)));
    }

    /**
     * The logged-in user's department, read only (user, 23 Nov: "check the user department from edit profile"):
     * the header's edit icon {@code imgEdit} (else the "Edit My Profile" row) opens EditProfileDataActivity, whose
     * {@code departmentText} shows userData.departmentName as a label; then Back, never Submit. "" when none is set
     * ("Select Department"); null when the screen or the field didn't show. Call on the Settings tab.
     */
    public String department() {
        boolean opened = false;
        try {
            driver.findElement(byId("imgEdit")).click();
            opened = true;
        } catch (WebDriverException ignored) {
        }
        if (!opened) {
            try {
                driver.findElement(AppiumBy.androidUIAutomator("new UiScrollable(new UiSelector().scrollable(true))"
                        + ".scrollIntoView(new UiSelector().text(\"Edit My Profile\"))")).click();
                opened = true;
            } catch (WebDriverException ignored) {
            }
        }
        if (!opened) return null;
        String dept = isVisible("departmentText", Duration.ofSeconds(15)) ? textOf("departmentText") : null;
        driver.navigate().back();
        pause(1000);
        return dept == null || dept.equalsIgnoreCase("Select Department") ? (dept == null ? null : "") : dept;
    }

    private String textOf(String id) {
        try {
            String t = waitVisible(id).getText();
            return t == null ? "" : t.trim();
        } catch (WebDriverException e) {
            return "";
        }
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
