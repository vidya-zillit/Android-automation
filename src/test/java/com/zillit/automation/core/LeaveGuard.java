package com.zillit.automation.core;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.util.List;

/**
 * Zillit's "Are you sure you want to leave the project?" (No / Yes) — Settings → "Leave This Project"
 * (SettingPage.kt showAlertDialog → leaveProjectApi; PersonalProjectPage.kt the same). "Yes" takes the user out of
 * the project, which the suite can't undo, so it is NEVER confirmed.
 *
 * <p>Why it exists (23 Nov, A001T): the Settings list keeps its scroll position, and "Leave This Project" is its
 * last row, right above the bottom navigation. A tap meant for the bottom nav's "Settings" landed on that row while
 * the screen was still settling, and the dialog came up; a back press happened to close it. Every generic prompt
 * clearer and every generic "Yes / OK / Confirm" click in the suite checks this first: it taps "No" and, where a
 * "Yes" was about to be clicked, refuses.
 */
public final class LeaveGuard {

    public static final String TEXT = "Are you sure you want to leave the project?";

    private static final By DIALOG = AppiumBy.androidUIAutomator("new UiSelector().text(\"" + TEXT + "\")");
    private static final By NO = AppiumBy.androidUIAutomator("new UiSelector().textMatches(\"(?i)no\")");

    private LeaveGuard() {
    }

    /** The leave-project dialog is on screen. */
    public static boolean shown(AndroidDriver driver) {
        try {
            return !driver.findElements(DIALOG).isEmpty();
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** When the leave-project dialog is up, closes it with "No" (else Back); true when it closed one. Never taps "Yes". */
    public static boolean dismiss(AndroidDriver driver) {
        if (!shown(driver)) return false;
        boolean tapped = false;
        try {
            List<WebElement> no = driver.findElements(NO);
            if (!no.isEmpty()) {
                no.get(0).click();
                tapped = true;
            }
        } catch (WebDriverException ignored) {
        }
        if (!tapped) {
            try {
                driver.navigate().back();
            } catch (WebDriverException ignored) {
            }
        }
        try {
            Thread.sleep(800);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        System.out.println(">>> closed Zillit's \"leave the project?\" dialog with " + (tapped ? "No" : "Back")
                + " (a tap meant elsewhere hit Settings → Leave This Project; never confirmed)");
        return true;
    }

    /** For a generic "Yes / OK / Confirm" click: throws instead of letting it confirm leaving the project. */
    public static void refuseIfShown(AndroidDriver driver, String what) {
        // A first-run dialog (Tutorial: No / Yes) over the screen would take this Yes; decline it first (FirstRunGuard).
        FirstRunGuard.dismiss(driver);
        if (dismiss(driver)) {
            throw new IllegalStateException("Zillit was asking \"" + TEXT + "\" when " + what
                    + " was about to tap Yes / OK; closed it with No instead (a stray tap hit Settings → Leave This Project)");
        }
    }
}
