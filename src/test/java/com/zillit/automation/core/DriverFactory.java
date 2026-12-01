package com.zillit.automation.core;

import io.appium.java_client.android.AndroidDriver;
import io.appium.java_client.android.options.UiAutomator2Options;

import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;

public final class DriverFactory {

    private DriverFactory() {
    }

    public static AndroidDriver create() {
        // zillit.systemPort (ZILLIT_SYSTEM_PORT): the base session's UiAutomator2 port, for a second run on another phone at
        // the same time (25 Nov: a Samsung-only lane beside the Nothing phone's run, which uses the default 8200).
        int port = 0;
        try {
            port = Config.has("zillit.systemPort") ? Integer.parseInt(Config.get("zillit.systemPort").trim()) : 0;
        } catch (NumberFormatException ignored) {
        }
        return create(Config.has("zillit.udid") ? Config.get("zillit.udid") : null, port);
    }

    /**
     * Creates a session bound to a specific device. Pass a distinct
     * {@code systemPort} per concurrent session on the same Appium server — the
     * UiAutomator2 driver opens a per-session bridge on that port and two
     * sessions sharing 8200 (the default) collide. Used by the two-device
     * (sender + receiver) suites. {@code systemPort <= 0} means "let Appium
     * pick" (fine for a single session).
     */
    public static AndroidDriver create(String udidOverride, int systemPort) {
        // noReset (default true): reuse the installed app instead of reinstalling
        // the ~362 MB APK on every session — the main cause of repeated relaunches,
        // especially painful on a physical device over USB.
        boolean noReset = !"false".equalsIgnoreCase(configOrDefault("zillit.noReset", "true"));

        UiAutomator2Options options = new UiAutomator2Options()
                .setDeviceName(Config.get("zillit.deviceName"))
                // Idle limit per session. The multi-device module suites leave a device idle while
                // another device or the web works, so config.properties raises it (zillit.newCommandTimeout).
                .setNewCommandTimeout(Duration.ofSeconds(newCommandTimeoutSeconds()))
                .setAdbExecTimeout(Duration.ofSeconds(60))
                .setAutoGrantPermissions(true)
                .setNoReset(noReset);

        if (systemPort > 0) {
            options.setSystemPort(systemPort);
            // Keep the mjpeg screen-stream port unique too, or the second session
            // fails to bind it.
            options.setMjpegServerPort(systemPort + 100);
        }

        String udid = udidOverride != null && !udidOverride.isBlank()
                ? udidOverride
                : (Config.has("zillit.udid") ? Config.get("zillit.udid") : null);
        if (udid != null) {
            options.setUdid(udid);
        }

        // Prefer launching an already-installed package (no reinstall) when one is
        // named; fall back to installing the APK.
        if (Config.has("zillit.appPackage")) {
            options.setAppPackage(Config.get("zillit.appPackage"))
                    .setAppActivity(Config.get("zillit.appActivity"))
                    .setAppWaitActivity("*");
        } else if (Config.has("zillit.apkPath")) {
            Path apk = Paths.get(Config.get("zillit.apkPath")).toAbsolutePath().normalize();
            if (!Files.exists(apk)) {
                throw new IllegalStateException(
                        "APK not found: " + apk + ". Build it first (./gradlew assembleDevelopDebug in Zillit-Android) "
                                + "or point zillit.apkPath / zillit.appPackage at what you want to test.");
            }
            options.setApp(apk.toString());
        } else {
            throw new IllegalStateException("Set either zillit.apkPath or zillit.appPackage in config.properties");
        }

        try {
            // Every command feeds the per-case stall watchdog's clock (and a stalled case's thread can't send any).
            return new AndroidDriver(io.appium.java_client.AppiumClientConfig.defaultConfig()
                    .baseUrl(new URL(Config.get("zillit.serverUrl"))).withFilter(Watchdog.FILTER), options);
        } catch (MalformedURLException e) {
            throw new IllegalStateException("Bad Appium server URL: " + Config.get("zillit.serverUrl"), e);
        }
    }

    /**
     * The app under test's package: zillit.appPackage when set, else the session's appPackage capability (read from
     * the APK), else the foreground package. Not the foreground package first: at launch the app's lock prompt
     * (a system window, {@link AppLock}) can be in front and read as com.android.systemui.
     */
    public static String appPackageOf(AndroidDriver driver) {
        if (Config.has("zillit.appPackage")) return Config.get("zillit.appPackage");
        try {
            Object cap = driver.getCapabilities().getCapability("appPackage");
            if (cap != null && !String.valueOf(cap).isBlank()) return String.valueOf(cap);
        } catch (RuntimeException ignored) {
        }
        return driver.getCurrentPackage();
    }

    private static long newCommandTimeoutSeconds() {
        try {
            return Long.parseLong(configOrDefault("zillit.newCommandTimeout", "120"));
        } catch (NumberFormatException e) {
            return 120;
        }
    }

    private static String configOrDefault(String key, String fallback) {
        String v = Config.get(key);
        return v.isEmpty() ? fallback : v;
    }
}
