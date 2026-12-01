package com.zillit.automation.core;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.util.List;

/**
 * Zillit's first-run dialogs, which show after a fresh install or a fresh login. They are always declined and never
 * accepted (parent session, 24 Nov: "tap No on that Tutorial dialog whenever it shows (and any other first-run
 * dialog), never Yes and never REQUEST"). They come from the app's code (Zillit-Android origin/development):
 * <ul>
 *   <li>BottomNavigationActivity (and PendingUserDashboard) show {@code showDialogWithButton}: header "Tutorial",
 *       message "Do you want to see Zillit Tutorial?", buttons No (leftButton) / Yes (rightButton). It shows the first
 *       time home opens ({@code SharedPref.isShowToolTip}). "Yes" starts the home tooltip tour, which covers the
 *       screen, so "No" is tapped.</li>
 *   <li>CallHealthCheck.maybePrompt shows an AlertDialog titled "Incoming calls may not ring", with buttons
 *       "Fix now" / "Not now". It is limited to once a week. "Fix now" opens system settings, so "Not now" is
 *       tapped.</li>
 * </ul>
 * The home banner "You do not have Posting Rights on this Home unit… REQUEST" is not a dialog. Nothing in the suite
 * taps its REQUEST (HomeChatPage only checks that it is visible).
 */
public final class FirstRunGuard {

    public static final String TUTORIAL = "Do you want to see Zillit Tutorial?";
    public static final String CALLS = "Incoming calls may not ring";

    private static final By TUTORIAL_SHOWN = AppiumBy.androidUIAutomator("new UiSelector().text(\"" + TUTORIAL + "\")");
    private static final By CALLS_SHOWN = AppiumBy.androidUIAutomator("new UiSelector().text(\"" + CALLS + "\")");
    /** The Tutorial dialog's "No", which is its leftButton; matched by exact text so "Yes" can never match. */
    private static final By NO = AppiumBy.androidUIAutomator("new UiSelector().resourceIdMatches(\".*:id/leftButton\").text(\"No\")");
    private static final By NO_TEXT = AppiumBy.androidUIAutomator("new UiSelector().text(\"No\")");
    private static final By NOT_NOW = AppiumBy.androidUIAutomator("new UiSelector().textMatches(\"(?i)not now\")");

    private FirstRunGuard() {
    }

    /**
     * Declines every first-run dialog on screen: Tutorial → "No", "Incoming calls may not ring" → "Not now". If its
     * button can't be found, presses Back. Returns true when it closed one. It never taps Yes, Fix now or REQUEST.
     */
    public static boolean dismiss(AndroidDriver driver) {
        boolean any = false;
        for (int i = 0; i < 3; i++) {
            if (present(driver, TUTORIAL_SHOWN)) {
                String how = click(driver, NO) || click(driver, NO_TEXT) ? "No" : back(driver);
                System.out.println(">>> closed Zillit's first-run \"Tutorial\" dialog with " + how + " (never Yes)");
                any = true;
            } else if (present(driver, CALLS_SHOWN)) {
                String how = click(driver, NOT_NOW) ? "Not now" : back(driver);
                System.out.println(">>> closed Zillit's \"" + CALLS + "\" dialog with " + how + " (never Fix now)");
                any = true;
            } else {
                break;
            }
            pause(800);
        }
        return any;
    }

    private static boolean present(AndroidDriver driver, By by) {
        try {
            return !driver.findElements(by).isEmpty();
        } catch (WebDriverException e) {
            return false;
        }
    }

    private static boolean click(AndroidDriver driver, By by) {
        try {
            List<WebElement> els = driver.findElements(by);
            if (els.isEmpty()) return false;
            els.get(0).click();
            return true;
        } catch (WebDriverException e) {
            return false;
        }
    }

    private static String back(AndroidDriver driver) {
        try {
            driver.navigate().back();
        } catch (WebDriverException ignored) {
        }
        return "Back";
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
