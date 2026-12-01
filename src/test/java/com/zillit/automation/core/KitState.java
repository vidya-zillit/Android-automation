package com.zillit.automation.core;

import org.openqa.selenium.json.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Cross-run state shared with the web Playwright kits and the iOS kits:
 * {@code ~/Downloads/zillit-e2e/<kit>/kit-state.json}. Same file, same shallow
 * merge as the web kits' {@code kitStateOf(kit)} (ah-shared.js), so all three
 * platforms draw from one sequence:
 *
 * <ul>
 *   <li>{@code timecard} → {@code runCounter}: each run takes the next number n and
 *       uses week {@code 1 + 2n} back for the weekly flow and {@code 2 + 2n} back for
 *       the completer, so no platform ever reuses another's week (time cards can't
 *       be deleted).</li>
 *   <li>{@code timecard} → {@code approvedWeeks}: weeks the web Time Card kit got
 *       approved, which the Payroll suites look at (read only here — like the iOS
 *       kit, the Android suites don't add to it).</li>
 * </ul>
 *
 * Override the folder with {@code -Dzillit.kitStateDir=/path} (tests of the kit itself).
 */
public final class KitState {

    private static final Json JSON = new Json();

    private KitState() {
    }

    private static Path file(String kit) {
        String base = Config.get("zillit.kitStateDir");
        Path dir = base.isEmpty()
                ? Paths.get(System.getProperty("user.home"), "Downloads", "zillit-e2e")
                : Paths.get(base);
        return dir.resolve(kit).resolve("kit-state.json");
    }

    /** The kit's current state (empty map when the file is missing or unreadable). */
    public static synchronized Map<String, Object> read(String kit) {
        Path f = file(kit);
        try {
            if (!Files.exists(f)) return new LinkedHashMap<>();
            Map<String, Object> m = JSON.toType(Files.readString(f, StandardCharsets.UTF_8), Json.MAP_TYPE);
            return m == null ? new LinkedHashMap<>() : new LinkedHashMap<>(m);
        } catch (IOException | RuntimeException e) {
            return new LinkedHashMap<>();
        }
    }

    /** Shallow-merges {@code patch} into the kit's state and writes it back (pretty JSON). */
    public static synchronized Map<String, Object> patch(String kit, Map<String, Object> patch) {
        Map<String, Object> next = read(kit);
        next.putAll(patch);
        next.put("updatedAt", Instant.now().toString());
        Path f = file(kit);
        try {
            Files.createDirectories(f.getParent());
            StringBuilder out = new StringBuilder();
            JSON.newOutput(out).setPrettyPrint(true).write(next);
            Files.writeString(f, out.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot write " + f, e);
        }
        return next;
    }

    /**
     * Takes this run's number from the Time Card counter (shared with the web and
     * iOS kits) and moves the counter on by one. Call ONCE per run and keep the value.
     */
    public static synchronized int takeTimecardRunNumber() {
        Object n = read("timecard").get("runCounter");
        int now = n instanceof Number num ? num.intValue() : 0;
        patch("timecard", Map.of("runCounter", now + 1));
        return now;
    }

    /** The newest week in a list key (by start), or null. */
    @SuppressWarnings("unchecked")
    public static synchronized Map<String, Object> newestWeek(String kit, String key) {
        Object cur = read(kit).get(key);
        Map<String, Object> best = null;
        long bestStart = Long.MIN_VALUE;
        if (cur instanceof List<?> l) {
            for (Object o : l) {
                if (o instanceof Map<?, ?> m && m.get("start") instanceof Number s && s.longValue() > bestStart) {
                    bestStart = s.longValue();
                    best = (Map<String, Object>) m;
                }
            }
        }
        return best;
    }
}
