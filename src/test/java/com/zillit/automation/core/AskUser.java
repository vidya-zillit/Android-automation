package com.zillit.automation.core;

import org.openqa.selenium.json.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * Asks the person running the suite for something only they can do (unlock the phone or the Zillit app) and
 * waits — the protocol of ios-e2e/shared/fixtures.js askUser. The question goes to
 * {@code <QA_OUT_DIR>/ask/<id>.json} ({"question": "…", "at": &lt;ms&gt;}); QA Agents shows it (question card,
 * chime, answer box) and writes the person's answer to {@code <QA_OUT_DIR>/answers/<id>.txt}. Without QA_OUT_DIR
 * (a terminal run) the question is printed and the wait is the same, ending when {@code until} sees the change.
 */
public final class AskUser {

    private static final AtomicInteger ASKED = new AtomicInteger();

    /** While a question waits, the Mac rings again this often. */
    static final Duration RING_AGAIN = Duration.ofMinutes(2);

    private AskUser() {
    }

    /** QA Agents' run folder (env QA_OUT_DIR, or -Dqa.outDir), or null on a terminal run. */
    static Path outDir() {
        String dir = System.getProperty("qa.outDir");
        if (dir == null || dir.isBlank()) dir = System.getenv("QA_OUT_DIR");
        return dir == null || dir.isBlank() ? null : Paths.get(dir.trim());
    }

    /**
     * Asks {@code question} and waits up to {@code max}: polls every second for the answer file and checks
     * {@code until} (may be null). Returns the answer, "(seen on the phone)" when {@code until} turned true first,
     * or "" when nothing came in time.
     */
    public static String ask(String key, String question, Duration max, BooleanSupplier until) {
        return ask(key, question, max, until, null);
    }

    /**
     * Rings the Mac once so the person hears it (user, 23 Nov: "ring me for these things like unlock device, plug in
     * and all"): the Glass sound, then {@code spoken} read out. Doesn't wait for it. Off with zillit.ringBell=false;
     * only on macOS.
     */
    static void ring(String spoken) {
        if ("false".equalsIgnoreCase(Config.get("zillit.ringBell"))) return;
        if (!System.getProperty("os.name", "").toLowerCase().contains("mac")) return;
        try {
            new ProcessBuilder("/bin/sh", "-c", "afplay /System/Library/Sounds/Glass.aiff; say \"$0\"", spoken)
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException ignored) {
            // A silent Mac must never fail the case.
        }
    }

    /** As {@link #ask(String, String, Duration, BooleanSupplier)}, ringing once with {@code spoken} (else the question). */
    public static String ask(String key, String question, Duration max, BooleanSupplier until, String spoken) {
        ring(spoken == null || spoken.isBlank() ? question : spoken);
        String id = key.replaceAll("[^A-Za-z0-9_-]", "-") + "-" + Long.toString(System.currentTimeMillis(), 36)
                + "-" + ASKED.incrementAndGet();
        Path out = outDir();
        Path askFile = out == null ? null : out.resolve("ask").resolve(id + ".json");
        Path answerFile = out == null ? null : out.resolve("answers").resolve(id + ".txt");
        if (askFile != null) {
            try {
                Files.createDirectories(askFile.getParent());
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("question", question);
                body.put("at", System.currentTimeMillis());
                Files.writeString(askFile, new Json().toJson(body), StandardCharsets.UTF_8);
            } catch (IOException e) {
                System.out.println(">>> couldn't write the question for QA Agents (" + askFile + "): " + e.getMessage());
                askFile = null;
            }
        }
        System.out.println(">>> waiting for you: " + question
                + (answerFile == null ? " (continues once the screen changes)" : " (answer in QA Agents)"));
        String sound = spoken == null || spoken.isBlank() ? question : spoken;
        try {
            long deadline = System.currentTimeMillis() + max.toMillis();
            long nextRing = System.currentTimeMillis() + RING_AGAIN.toMillis();
            while (System.currentTimeMillis() < deadline) {
                // Still waiting: ring again, so a person who stepped away hears it (parent session, 24 Nov: "a sound
                // every time a phone needs them").
                if (System.currentTimeMillis() >= nextRing) {
                    ring(sound);
                    nextRing = System.currentTimeMillis() + RING_AGAIN.toMillis();
                }
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return "";
                }
                if (answerFile != null && Files.exists(answerFile)) {
                    try {
                        String text = Files.readString(answerFile, StandardCharsets.UTF_8).trim();
                        Files.deleteIfExists(answerFile);
                        return text.isEmpty() ? "(answered)" : text;
                    } catch (IOException ignored) {
                        // QA Agents may still be writing it: read it on the next pass.
                    }
                }
                try {
                    if (until != null && until.getAsBoolean()) return "(seen on the phone)";
                } catch (RuntimeException ignored) {
                }
            }
            return "";
        } finally {
            if (askFile != null) {
                try {
                    Files.deleteIfExists(askFile);
                } catch (IOException ignored) {
                }
            }
        }
    }
}
