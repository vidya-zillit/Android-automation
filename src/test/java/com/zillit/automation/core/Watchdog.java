package com.zillit.automation.core;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.InvocationInterceptor;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;
import org.openqa.selenium.remote.http.Filter;
import org.opentest4j.AssertionFailedError;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Per-case stall watchdog (the user's standing rule, via the parent session, 25 Nov ~02:00): when a case makes no progress
 * for 3 minutes — no phone command and no web step completing — it FAILS with a screenshot and the run moves both phones
 * to the next case at once; the cause is looked into apart from the run, never while the phones wait.
 *
 * <p>Progress is one clock: every Appium HTTP command (start and end, through {@link #FILTER} on every driver) and every web
 * step's start and end ({@link WebSteps}). A case runs on its own thread; this extension watches the clock and, after
 * {@code zillit.stallSeconds} (default 180; 0 = off) without a tick, fences that thread (its further phone commands and
 * web steps are refused, so it can't touch the phones while the next case runs), interrupts it, ends the web step in
 * flight, and fails the case. {@link FailureScreenshot} then takes the usual screenshots on the JUnit thread.
 */
public final class Watchdog implements InvocationInterceptor {

    private static volatile long last = System.currentTimeMillis();
    private static volatile String lastWhat = "case start";
    private static final Set<Thread> FENCED = ConcurrentHashMap.newKeySet();

    /** Thrown into a fenced (stalled, already failed) case's thread when it tries to go on. */
    public static final class Stopped extends AssertionFailedError {
        Stopped(String m) {
            super(m);
        }
    }

    /** One tick of progress. */
    public static void touch(String what) {
        last = System.currentTimeMillis();
        lastWhat = what;
    }

    /** Refuses a stalled case's thread (it already failed; the next case owns the phones and the web now). */
    public static void guard() {
        if (FENCED.contains(Thread.currentThread())) {
            throw new Stopped("this case was stopped by the stall watchdog; the run has moved on");
        }
    }

    /** On every driver's HTTP client: a command is progress, and a stalled case's thread can't send any. */
    public static final Filter FILTER = next -> req -> {
        guard();
        touch("phone " + req.getMethod() + " " + tail(req.getUri()));
        try {
            return next.execute(req);
        } finally {
            touch("phone reply " + tail(req.getUri()));
        }
    };

    private static String tail(String uri) {
        int i = uri.indexOf("/session/");
        String s = i < 0 ? uri : uri.substring(Math.min(uri.length(), i + 9 + 36));
        return s.isEmpty() ? uri : s;
    }

    static long limitMs() {
        String v = Config.get("zillit.stallSeconds");
        try {
            return v.isBlank() ? 180_000 : Long.parseLong(v.trim()) * 1000;
        } catch (NumberFormatException e) {
            return 180_000;
        }
    }

    @Override
    public void interceptTestMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> invocationContext,
            ExtensionContext extensionContext) throws Throwable {
        long limit = limitMs();
        if (limit <= 0) {
            invocation.proceed();
            return;
        }
        touch("case start");
        AtomicReference<Throwable> error = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        String name = extensionContext.getDisplayName();
        Thread t = new Thread(() -> {
            try {
                invocation.proceed();
            } catch (Throwable e) {
                error.set(e);
            } finally {
                done.countDown();
            }
        }, "case " + (name.length() > 60 ? name.substring(0, 60) : name));
        t.setDaemon(true);
        t.start();
        while (!done.await(2, TimeUnit.SECONDS)) {
            long idle = System.currentTimeMillis() - last;
            if (idle < limit) continue;
            String what = lastWhat;
            FENCED.add(t);
            t.interrupt();
            WebSteps.abortInFlight();
            touch("stalled case stopped");
            System.out.println(">>> STALLED: no phone command and no web step for " + idle / 1000 + " s (last: " + what
                    + ") — the case is failed and the run moves on");
            throw new AssertionFailedError("STALLED (3-min watchdog): no phone command and no web step for " + idle / 1000
                    + " s; the last progress was \"" + what + "\". The case was stopped so the phones go on to the next case.");
        }
        Throwable e = error.get();
        if (e != null) throw e;
    }
}
