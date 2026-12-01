package com.zillit.automation.core;

import org.junit.jupiter.api.Assertions;
import org.openqa.selenium.json.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * The web half of the Android suites. User, 21 Nov: "accountant side will always be on web
 * side. android will do its own step" — the devices act as the crew-side users (user,
 * approver, coordinator) and every accountant / admin step (rights, approval levels, Ready to
 * Collect, audit, posting, top-ups, invoice Accept …) runs on the web, as the iOS kits do.
 *
 * <p>It runs {@code tools/web-steps/run.mjs}, which calls the iOS kits' own
 * {@code ios-e2e/<kit>/web-steps.js} functions (themselves wrapping the web kits' helpers) in
 * the QA Agents web login. A web step that can't be done FAILS the case with the step, the
 * error and what the web showed — never a skip.
 *
 * <p>Config: {@code zillit.webProfile} (env ZILLIT_WEB_PROFILE, else IOS_WEB_PROFILE) = the
 * signed-in QA Agents web profile folder (e.g. ~/Documents/zillit/qa-agents/data/profiles/web-1);
 * {@code zillit.webAgent} (its name, for messages); {@code zillit.iosE2eDir} (default
 * ~/Documents/zillit/ios-e2e); {@code zillit.node} (default "node");
 * {@code zillit.webHeadless} (default true).
 */
public final class WebSteps {

    private static final Json JSON = new Json();

    /** Names whose own web login must not do the next steps (set by RoleSuiteTest.web: user1's records). */
    static final ThreadLocal<java.util.Set<String>> NOT_AS = ThreadLocal.withInitial(java.util.HashSet::new);

    private WebSteps() {
    }

    /** One web step: {@code fn(page, ...args)} from the kit's web-steps.js (or {@code module}). */
    public record Step(String fn, List<Object> args, boolean page, String module) {
    }

    public static Step step(String fn, Object... args) {
        return new Step(fn, Arrays.asList(args), true, null);
    }

    /** A step that takes no page (e.g. a pure helper). */
    public static Step noPage(String fn, Object... args) {
        return new Step(fn, Arrays.asList(args), false, null);
    }

    /** A step from another ios-e2e module, e.g. {@code from("shared/web-admin.js", "setDeptLevels", …)}. */
    public static Step from(String module, String fn, Object... args) {
        return new Step(fn, Arrays.asList(args), true, module);
    }

    /** {name, designation} of a device user, the shape the web steps take. */
    public static Map<String, Object> person(DeviceUser u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", u.name());
        m.put("designation", u.designation());
        return m;
    }

    private static String cfg(String key, String env, String fallback) {
        String v = Config.get(key);
        if (v.isEmpty() && env != null) {
            String e = System.getenv(env);
            if (e != null && !e.isBlank()) v = e.trim();
        }
        return v.isEmpty() ? fallback : v;
    }

    /** True when a web login is configured (the suites still FAIL, not skip, when a step needs it and it's missing). */
    public static boolean configured() {
        return !cfg("zillit.webProfile", "IOS_WEB_PROFILE", "").isEmpty();
    }

    /**
     * Runs the steps in ONE web session (in order) for {@code kit} (an ios-e2e folder:
     * "timecard", "cash-expenses" …) and returns each step's result (JSON-decoded).
     * Fails the calling case with the web's own words when any step can't be done.
     */
    public static List<Object> run(String kit, String label, Step... steps) {
        Watchdog.guard();
        Watchdog.touch("web step start: " + label);
        try {
            return run0(kit, label, steps);
        } finally {
            Watchdog.touch("web step end: " + label);
        }
    }

    /** The one-shot node run in flight (the watchdog ends it when its case stalls). */
    private static volatile Process oneShot;
    /** Whether the warm server is working on a request now. */
    private static volatile boolean serverBusy;

    /**
     * The stall watchdog stopped a case: end its web step at once (the one-shot node run, or the warm server mid-request,
     * which the next web step starts again), so the next case doesn't queue behind it.
     */
    static void abortInFlight() {
        Process p = oneShot;
        if (p != null && p.isAlive()) p.destroyForcibly();
        Process s = server;
        if (serverBusy && s != null && s.isAlive()) {
            System.out.println(">>> watchdog: ending the warm web server mid-step (the next web step starts a new one)");
            s.destroy();
        }
    }

    private static List<Object> run0(String kit, String label, Step... steps) {
        String profile = cfg("zillit.webProfile", "IOS_WEB_PROFILE", "");
        String agent = cfg("zillit.webAgent", "IOS_WEB_AGENT", profile.isEmpty() ? "the web login"
                : Paths.get(profile).getFileName().toString());
        if (profile.isEmpty()) {
            Assertions.fail("Web step \"" + label + "\" needs the web login: set ZILLIT_WEB_PROFILE to a signed-in "
                    + "QA Agents web profile (e.g. ~/Documents/zillit/qa-agents/data/profiles/web-1)");
        }
        Path ios = Paths.get(cfg("zillit.iosE2eDir", null,
                Paths.get(System.getProperty("user.home"), "Documents", "zillit", "ios-e2e").toString()));
        Path script = Paths.get("tools", "web-steps", "run.mjs").toAbsolutePath();
        try {
            Path dir = Files.createDirectories(Paths.get("build", "web-steps"));
            String stamp = kit + "-" + System.currentTimeMillis();
            Path reqFile = dir.resolve(stamp + "-request.json");
            Path outFile = dir.resolve(stamp + "-result.json");
            List<Object> list = new ArrayList<>();
            for (Step s : steps) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("fn", s.fn());
                m.put("args", s.args());
                m.put("page", s.page());
                if (s.module() != null) m.put("module", s.module());
                list.add(m);
            }
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("iosDir", ios.toAbsolutePath().toString());
            req.put("kit", kit);
            req.put("shot", Paths.get("build", "screenshots", "WEB__" + stamp + ".png").toAbsolutePath().toString());
            req.put("steps", list);
            if (!NOT_AS.get().isEmpty()) req.put("notAs", new java.util.ArrayList<>(NOT_AS.get()));
            Files.writeString(reqFile, JSON.toJson(req), StandardCharsets.UTF_8);
            System.out.println(">>> web (" + agent + ") · " + kit + " · " + label);

            // The warm browser first (one web-step server per kit run, its login kept open); the one-shot run below only
            // when it is off (zillit.webServer=false), it exited, or it handed the request back (notAs names its login).
            Map<String, Object> warm = viaServer(dir, stamp, JSON.toJson(req), profile, agent, script);
            if (warm != null && !Boolean.TRUE.equals(warm.get("fallback"))) return results(warm, kit, label);
            if (warm != null) System.out.println(">>> web: " + warm.get("error") + " — this step opens a login of its own");

            ProcessBuilder pb = new ProcessBuilder(cfg("zillit.node", null, "node"), script.toString(),
                    reqFile.toAbsolutePath().toString(), outFile.toAbsolutePath().toString());
            env(pb, profile, agent);
            pb.redirectErrorStream(true);
            pb.redirectOutput(dir.resolve(stamp + ".log").toFile());
            Process proc = pb.start();
            oneShot = proc;
            if (!proc.waitFor(15, TimeUnit.MINUTES)) {
                proc.destroyForcibly();
                Assertions.fail("Web step \"" + label + "\" timed out after 15 min (log: " + dir.resolve(stamp + ".log") + ")");
            }
            if (!Files.exists(outFile)) {
                Assertions.fail("Web step \"" + label + "\" didn't run (exit " + proc.exitValue() + "): "
                        + tail(dir.resolve(stamp + ".log")));
            }
            return results(JSON.toType(Files.readString(outFile, StandardCharsets.UTF_8), Json.MAP_TYPE), kit, label);
        } catch (IOException e) {
            Assertions.fail("Web step \"" + label + "\" couldn't start node (" + e.getMessage() + ")");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            Assertions.fail("Web step \"" + label + "\" was interrupted");
        }
        return List.of();
    }

    /** A run's result: its step results, or the calling case FAILS with the web's own words. */
    private static List<Object> results(Map<String, Object> res, String kit, String label) {
        if (!Boolean.TRUE.equals(res.get("ok"))) {
            Assertions.fail("Web step \"" + label + "\" failed at " + kit + "/" + res.get("step") + ": " + res.get("error")
                    + (res.get("page") == null ? "" : " — the web showed: " + res.get("page")));
        }
        Object r = res.get("results");
        @SuppressWarnings("unchecked")
        List<Object> results = r instanceof List<?> l ? (List<Object>) l : List.of();
        String warm = res.get("ms") instanceof Number n ? ", warm, " + Math.round(n.doubleValue() / 1000) + " s" : "";
        System.out.println(">>> web " + label + (res.get("agent") == null ? "" : " [by " + res.get("agent") + warm + "]") + " → " + JSON.toJson(results));
        return results;
    }

    private static void env(ProcessBuilder pb, String profile, String agent) {
        // The web steps work in the same project as the phones (zillit.project, e.g. -Dzillit.project=…), not only when
        // ZILLIT_PROJECT was exported: run.mjs, the iOS steps and the AD web kit each read their own variable.
        String project = Config.get("zillit.project");
        if (!project.isBlank()) {
            pb.environment().put("ZILLIT_PROJECT", project.trim());
            pb.environment().put("IOS_PROJECT", project.trim());
            pb.environment().put("E2E_AD_PROJECT", project.trim());
        }
        pb.environment().put("IOS_WEB_PROFILE", profile);
        pb.environment().put("IOS_WEB_AGENT", agent);
        if (!"false".equalsIgnoreCase(Config.get("zillit.webHeadless"))) pb.environment().put("E2E_HEADLESS", "1");
    }

    // ---------------------------------------------------------------- the warm web-step server (one per kit run)

    private static Process server;
    private static Path serverDir;
    private static int serverDeaths;
    private static boolean stopHook;

    /**
     * Sends one request to this JVM's web-step server (run.mjs --serve), starting it on first use: it keeps one browser
     * context open on the login it gets (extra login first, web-1 when that one is busy), inside the project, so a web
     * step costs seconds instead of a Chrome launch and login check (the user, via the parent session, 25 Nov ~01:30:
     * phones idled on every web step). The server closes the browser when this JVM exits (shutdown hook, and it watches
     * this JVM's pid), so the login is free between kits. null = no server answer: the caller runs the step one-shot.
     */
    private static synchronized Map<String, Object> viaServer(Path dir, String stamp, String reqJson, String profile, String agent,
            Path script) throws IOException, InterruptedException {
        if ("false".equalsIgnoreCase(Config.get("zillit.webServer")) || serverDeaths >= 2) return null;
        if (server == null || !server.isAlive()) {
            serverDir = Files.createDirectories(dir.resolve("server-" + ProcessHandle.current().pid() + "-" + System.currentTimeMillis()));
            ProcessBuilder pb = new ProcessBuilder(cfg("zillit.node", null, "node"), script.toString(), "--serve",
                    serverDir.toAbsolutePath().toString());
            env(pb, profile, agent);
            pb.environment().put("WEB_SERVER_PARENT", String.valueOf(ProcessHandle.current().pid()));
            pb.redirectErrorStream(true);
            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(serverDir.resolve("server.log").toFile()));
            server = pb.start();
            if (!stopHook) {
                Runtime.getRuntime().addShutdownHook(new Thread(WebSteps::stopServer, "web-server-stop"));
                stopHook = true;
            }
            System.out.println(">>> web server started (one warm login for this kit run): " + serverDir.resolve("server.log"));
        }
        Path tmp = serverDir.resolve(stamp + ".req.tmp");
        Path reqPath = serverDir.resolve(stamp + ".req.json");
        Path outPath = serverDir.resolve(stamp + ".out.json");
        Files.writeString(tmp, reqJson, StandardCharsets.UTF_8);
        Files.move(tmp, reqPath, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        long deadline = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(15);
        serverBusy = true;
        try {
            return awaitServer(outPath, reqPath, deadline);
        } finally {
            serverBusy = false;
        }
    }

    private static Map<String, Object> awaitServer(Path outPath, Path reqPath, long deadline) throws IOException, InterruptedException {
        while (!Files.exists(outPath)) {
            if (!server.isAlive()) {
                serverDeaths++;
                Files.deleteIfExists(reqPath);
                System.out.println(">>> web server exited (exit " + server.exitValue() + ": " + tail(serverDir.resolve("server.log"))
                        + ") — this step runs on a browser of its own");
                server = null;
                return null;
            }
            if (System.currentTimeMillis() > deadline) {
                stopServer();
                Assertions.fail("Web step timed out after 15 min on the web server (log: " + serverDir.resolve("server.log") + ")");
            }
            Thread.sleep(200);
        }
        return JSON.toType(Files.readString(outPath, StandardCharsets.UTF_8), Json.MAP_TYPE);
    }

    /** Asks the server to close its browser (the kit run is over), and ends it if it doesn't within 15 s. */
    static synchronized void stopServer() {
        Process p = server;
        server = null;
        if (p == null || !p.isAlive()) return;
        try {
            Files.writeString(serverDir.resolve("stop"), "stop", StandardCharsets.UTF_8);
            if (!p.waitFor(15, TimeUnit.SECONDS)) p.destroy();
            if (!p.waitFor(5, TimeUnit.SECONDS)) p.destroyForcibly();
        } catch (IOException | InterruptedException e) {
            p.destroyForcibly();
        }
    }

    private static String tail(Path log) {
        try {
            List<String> lines = Files.readAllLines(log, StandardCharsets.UTF_8);
            return String.join(" | ", lines.subList(Math.max(0, lines.size() - 8), lines.size()));
        } catch (IOException e) {
            return "(no log)";
        }
    }
}
