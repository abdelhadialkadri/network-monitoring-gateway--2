package edu.netwatch.simulator;

import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

/** Thread-safe request counters and latency percentiles for one simulator run. */
public final class RunStats {

    private final AtomicLong requests = new AtomicLong();
    private final AtomicLong errors = new AtomicLong();
    private final ConcurrentLinkedQueue<Long> latenciesNanos = new ConcurrentLinkedQueue<>();

    /** Records one HTTP request attempt; success is false for network errors and non-expected statuses. */
    public void record(long latencyNanos, boolean success) {
        requests.incrementAndGet();
        if (!success) {
            errors.incrementAndGet();
        }
        latenciesNanos.add(Math.max(0L, latencyNanos));
    }

    public long requests() {
        return requests.get();
    }

    public long errors() {
        return errors.get();
    }

    public long successes() {
        return requests.get() - errors.get();
    }

    public double requestsPerSecond(long elapsedMillis) {
        if (elapsedMillis <= 0) {
            return 0.0;
        }
        return requests.get() / (elapsedMillis / 1000.0);
    }

    /** Nearest-rank p50 in milliseconds (the middle request). */
    public long p50Millis() {
        return percentileMillis(50.0);
    }

    /** Nearest-rank p99 in milliseconds (how long unlucky users wait). */
    public long p99Millis() {
        return percentileMillis(99.0);
    }

    public long percentileMillis(double percentile) {
        Long[] boxed = latenciesNanos.toArray(new Long[0]);
        if (boxed.length == 0) {
            return 0L;
        }
        long[] sorted = new long[boxed.length];
        for (int i = 0; i < boxed.length; i++) {
            sorted[i] = boxed[i];
        }
        Arrays.sort(sorted);
        return percentileFromSorted(sorted, percentile);
    }

    private static long percentileFromSorted(long[] sorted, double percentile) {
        if (sorted.length == 0) {
            return 0L;
        }
        double p = Math.max(0.0, Math.min(100.0, percentile));
        int index = (int) Math.ceil(p / 100.0 * sorted.length) - 1;
        if (index < 0) {
            index = 0;
        }
        if (index >= sorted.length) {
            index = sorted.length - 1;
        }
        // Convert nanoseconds to whole milliseconds (rounded).
        return Math.round(sorted[index] / 1_000_000.0);
    }

    public String summary(long elapsedMillis) {
        Long[] boxed = latenciesNanos.toArray(new Long[0]);
        long[] sorted = new long[boxed.length];
        for (int i = 0; i < boxed.length; i++) {
            sorted[i] = boxed[i];
        }
        Arrays.sort(sorted);
        long p50 = percentileFromSorted(sorted, 50.0);
        long p99 = percentileFromSorted(sorted, 99.0);
        double rps = requestsPerSecond(elapsedMillis);
        return String.format(
                Locale.ROOT,
                "Simulator summary: requests=%d errors=%d requests/s=%.2f p50=%dms p99=%dms duration=%.1fs",
                requests.get(), errors.get(), rps, p50, p99, elapsedMillis / 1000.0);
    }
}
