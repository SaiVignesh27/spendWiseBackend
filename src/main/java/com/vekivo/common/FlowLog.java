package com.vekivo.common;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

/**
 * Times one named step of a user flow and logs it, so slow steps are visible in the terminal.
 * Each line carries the request id and user id from MDC (see {@link RequestLoggingFilter}).
 */
public final class FlowLog {
    private static final Logger LOG = LoggerFactory.getLogger("flow");

    private static final ExecutorService PARALLEL = Executors.newVirtualThreadPerTaskExecutor();

    private FlowLog() {
    }

    public static <T> T step(String flow, String step, Supplier<T> work) {
        long started = System.nanoTime();
        try {
            return work.get();
        } finally {
            long durationMs = elapsedMs(started);
            LOG.atInfo().addKeyValue("flow", flow).addKeyValue("step", step).addKeyValue("durationMs", durationMs)
                    .log("flow={} step={} durationMs={}", flow, step, durationMs);
        }
    }

    /** Starts a timed step on its own thread so independent database calls overlap instead of queueing. */
    public static <T> CompletableFuture<T> async(String flow, String step, Supplier<T> work) {
        Map<String, String> mdc = MDC.getCopyOfContextMap();
        return CompletableFuture.supplyAsync(() -> {
            if (mdc != null) MDC.setContextMap(mdc);
            try {
                return step(flow, step, work);
            } finally {
                MDC.clear();
            }
        }, PARALLEL);
    }

    /** Waits for an {@link #async} step, rethrowing its original exception. */
    public static <T> T await(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException ex) {
            if (ex.getCause() instanceof RuntimeException runtime) throw runtime;
            throw ex;
        }
    }

    public static void run(String flow, String step, Runnable work) {
        step(flow, step, () -> {
            work.run();
            return null;
        });
    }

    public static long elapsedMs(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }
}
