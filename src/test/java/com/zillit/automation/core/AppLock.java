package com.zillit.automation.core;

import io.appium.java_client.AppiumBy;
import io.appium.java_client.android.AndroidDriver;
import io.appium.java_client.android.nativekey.AndroidKey;
import io.appium.java_client.android.nativekey.KeyEvent;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * A locked phone or a locked Zillit app: the suite asks the person to unlock it and waits (user, 23 Nov: "for pin
 * the qa agent app should inform me to unlock the app or phone"). No code is ever typed.
 *
 * <p>The app's lock, from its code (Zillit-Android origin/development):
 * <ul>
 *   <li>ZillitApplication.kt:384 turns the app lock ON at every start ({@code SharedPref.setAppLock(true)}).</li>
 *   <li>SplashActivity.checkForAppLock then calls AppLockHandler.enableBioMetric: a system BiometricPrompt titled
 *       "Authentication Required", subtitle "Authenticate to proceed", allowing BIOMETRIC_STRONG or
 *       DEVICE_CREDENTIAL (fingerprint, or the device's screen-lock PIN / password). It is a system window
 *       (com.android.systemui), so it has no app ids; its title and subtitle are matched.</li>
 *   <li>Cancelled, Splash shows a snackbar "Authentication is required to Continue." with "Try Again" (strings
 *       auth_required_to_continue / try_again); Try Again prompts again.</li>
 *   <li>The same prompt guards opening a notification (NotificationLockHandlerActivity) and Share (SharePage).</li>
 *   <li>A device with no screen lock never shows it (AppLockHandler: "Device authentication is not enabled." →
 *       Splash turns the lock off).</li>
 * </ul>
 * The phone's own lock is the keyguard ({@code isDeviceLocked}, Appium's {@code mobile: isLocked}): the screen
 * is woken once (KEYCODE_WAKEUP), and if it is still locked the person is asked.
 */
public final class AppLock {

    /** AppLockHandler.showBiometricPrompt's PromptInfo. */
    static final String TITLE = "Authentication Required";
    static final String SUBTITLE = "Authenticate to proceed";
    static final String SNACK = "Authentication is required to Continue.";

    private static final By PROMPT = AppiumBy.androidUIAutomator(
            "new UiSelector().textMatches(\"(" + TITLE + "|" + SUBTITLE + ")\")");
    private static final By SNACKBAR = AppiumBy.androidUIAutomator("new UiSelector().text(\"" + SNACK + "\")");
    private static final By TRY_AGAIN = AppiumBy.androidUIAutomator("new UiSelector().textMatches(\"(?i)try again\")");

    /** How long the person has to unlock (as the iOS kits' askUser). */
    static final Duration WAIT = Duration.ofMinutes(15);

    private static final Map<AndroidDriver, String> NAMES = new WeakHashMap<>();
    private static final Map<AndroidDriver, Long> WOKEN = new WeakHashMap<>();

    private AppLock() {
    }

    /** What is locked now, or null. */
    private enum Lock { PHONE, APP }

    /**
     * When the phone (keyguard) or the Zillit app (its lock prompt / "Try Again" snackbar) is locked, asks the
     * person to unlock it (QA Agents, or the terminal) and waits until the lock is gone or they answer, up to
     * 15 minutes. Returns true when something was locked, false when nothing was. Throws (failing the case) when
     * it is still locked after the wait, with what the screen showed. {@code who} names the role (user1, A, …),
     * may be null.
     */
    public static boolean waitIfLocked(AndroidDriver driver, String who) {
        wake(driver);
        Lock lock = lockShown(driver, true);
        if (lock == null) return false;
        String device = deviceName(driver);
        String label = device + (who == null || who.isBlank() ? "" : " (" + who + ")");
        String question = lock == Lock.PHONE
                ? "Unlock " + label + ": the phone is locked"
                : "Unlock Zillit on " + label + ": it's showing its lock screen";
        String key = (lock == Lock.PHONE ? "unlock-phone-" : "unlock-zillit-") + (who == null ? device : who);
        // Spoken on the Mac (and again every 2 minutes while it waits): the phone as the person calls it, and what to do.
        String phoneName = spokenName(driver, device);
        String spoken = lock == Lock.PHONE ? "Unlock the " + phoneName + ". The test is waiting."
                : "Unlock Zillit on the " + phoneName + ". The test is waiting.";
        String answer = AskUser.ask(key, question, WAIT, () -> lockShown(driver, false) == null, spoken);
        Lock still = lockShown(driver, false);
        if (still == null) {
            System.out.println(">>> " + label + " unlocked — continuing");
            pause(3000); // let Zillit get past Splash before anything looks at the screen
            return true;
        }
        if (!answer.isEmpty()) {
            // Answered: carry on, as the person asked (a later check asks again if it's still locked).
            System.out.println(">>> " + label + ": answered \"" + answer + "\" — continuing (still reads locked: " + seen(driver) + ")");
            return true;
        }
        throw new IllegalStateException((still == Lock.PHONE ? "The phone " + label : "Zillit on " + label)
                + " stayed locked for " + WAIT.toMinutes() + " minutes and nobody answered (" + seen(driver) + ")");
    }

    /**
     * Wakes a dark screen with KEYCODE_WAKEUP, which does nothing on a lit one. At most every 20 s per phone, since this
     * runs at every prompt clearing. Why (24 Nov, SM-A156E): during a web step the screen went dark before the keyguard
     * locked. isDeviceLocked read false, so nothing woke it, the screen read "no text" and the Tools tab couldn't open
     * (Asset Register AAR-05, AAR-07, AAR-08).
     */
    private static void wake(AndroidDriver driver) {
        long now = System.currentTimeMillis();
        synchronized (WOKEN) {
            Long last = WOKEN.get(driver);
            if (last != null && now - last < 20_000) return;
            WOKEN.put(driver, now);
        }
        try {
            driver.pressKey(new KeyEvent(AndroidKey.WAKEUP));
        } catch (WebDriverException ignored) {
        }
    }

    /**
     * The lock showing now, or null. {@code nudge}: wake a dark screen once, and tap Splash's "Try Again" so the
     * prompt is up for the person.
     */
    private static Lock lockShown(AndroidDriver driver, boolean nudge) {
        if (deviceLocked(driver)) {
            if (!nudge) return Lock.PHONE;
            try {
                driver.pressKey(new KeyEvent(AndroidKey.WAKEUP));
            } catch (WebDriverException ignored) {
            }
            pause(1000);
            if (deviceLocked(driver)) return Lock.PHONE;
        }
        if (present(driver, PROMPT)) return Lock.APP;
        if (present(driver, SNACKBAR)) {
            if (nudge) {
                click(driver, TRY_AGAIN);
                pause(2000);
                if (present(driver, PROMPT)) return Lock.APP;
            }
            return present(driver, SNACKBAR) || present(driver, PROMPT) ? Lock.APP : null;
        }
        return null;
    }

    private static boolean deviceLocked(AndroidDriver driver) {
        try {
            return driver.isDeviceLocked();
        } catch (WebDriverException e) {
            return false;
        }
    }

    /** The device's model (session capability / mobile: deviceInfo), else its serial. */
    static String deviceName(AndroidDriver driver) {
        synchronized (NAMES) {
            String cached = NAMES.get(driver);
            if (cached != null) return cached;
        }
        String name = null;
        try {
            Object model = driver.getCapabilities().getCapability("deviceModel");
            if (model != null && !String.valueOf(model).isBlank()) name = String.valueOf(model);
        } catch (RuntimeException ignored) {
        }
        if (name == null) {
            try {
                Object info = driver.executeScript("mobile: deviceInfo");
                if (info instanceof Map<?, ?> m && m.get("model") != null) name = String.valueOf(m.get("model"));
            } catch (RuntimeException ignored) {
            }
        }
        String udid = null;
        try {
            Object u = driver.getCapabilities().getCapability("udid");
            if (u == null) u = driver.getCapabilities().getCapability("deviceUDID");
            if (u != null) udid = String.valueOf(u);
        } catch (RuntimeException ignored) {
        }
        String out = name == null ? (udid == null ? "the phone" : udid) : (udid == null ? name : name + " [" + udid + "]");
        synchronized (NAMES) {
            NAMES.put(driver, out);
        }
        return out;
    }

    /**
     * The phone as the person calls it, for the spoken prompt: "Nothing phone" (the A001T), "Samsung" (SM-A156E), else
     * its maker and model. Read from {@code mobile: deviceInfo}'s manufacturer, falling back to the model in
     * {@code device}.
     */
    static String spokenName(AndroidDriver driver, String device) {
        String maker = "";
        try {
            Object info = driver.executeScript("mobile: deviceInfo");
            if (info instanceof Map<?, ?> m && m.get("manufacturer") != null) maker = String.valueOf(m.get("manufacturer")).trim();
        } catch (RuntimeException ignored) {
        }
        String model = device.contains(" [") ? device.substring(0, device.indexOf(" [")) : device;
        if (maker.equalsIgnoreCase("nothing") || model.matches("(?i)A0\\d{2}T?")) return "Nothing phone";
        if (maker.equalsIgnoreCase("samsung") || model.matches("(?i)SM[-_].*")) return "Samsung";
        return (maker.isEmpty() ? "" : maker + " ") + model + " phone";
    }

    /** The screen's visible texts (never an input field's), for failure messages. */
    private static String seen(AndroidDriver driver) {
        List<String> out = new ArrayList<>();
        try {
            for (WebElement e : driver.findElements(AppiumBy.androidUIAutomator("new UiSelector().textMatches(\".+\")"))) {
                if ("android.widget.EditText".equals(e.getAttribute("class"))) continue;
                String t = e.getText();
                if (t != null && !t.isBlank() && !out.contains(t.trim())) out.add(t.trim());
                if (out.size() >= 12) break;
            }
        } catch (WebDriverException ignored) {
        }
        String pkg;
        try {
            pkg = driver.getCurrentPackage();
        } catch (WebDriverException e) {
            pkg = "?";
        }
        return (deviceLocked(driver) ? "phone locked · " : "") + pkg + ": " + (out.isEmpty() ? "no text" : String.join(" | ", out));
    }

    private static boolean present(AndroidDriver driver, By by) {
        try {
            return !driver.findElements(by).isEmpty();
        } catch (WebDriverException e) {
            return false;
        }
    }

    private static void click(AndroidDriver driver, By by) {
        try {
            List<WebElement> els = driver.findElements(by);
            if (!els.isEmpty()) els.get(0).click();
        } catch (WebDriverException ignored) {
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
