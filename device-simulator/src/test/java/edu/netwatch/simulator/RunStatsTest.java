package edu.netwatch.simulator;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunStatsTest {

    @Test
    void computesCountersPercentilesAndRate() {
        RunStats stats = new RunStats();
        for (int millis : new int[]{50, 10, 30, 20, 40}) {
            stats.record(millis * 1_000_000L, true);
        }
        stats.record(100 * 1_000_000L, false);

        assertEquals(6, stats.requests());
        assertEquals(1, stats.errors());
        assertEquals(5, stats.successes());
        assertEquals(3.0, stats.requestsPerSecond(2000), 0.0001);

        // Sorted latencies (ms): 10, 20, 30, 40, 50, 100
        assertEquals(30, stats.p50Millis());
        assertEquals(100, stats.p99Millis());

        String summary = stats.summary(2000);
        assertTrue(summary.contains("requests=6"));
        assertTrue(summary.contains("errors=1"));
        assertTrue(summary.contains("requests/s=3.00"));
        assertTrue(summary.contains("p50=30ms"));
        assertTrue(summary.contains("p99=100ms"));
    }

    @Test
    void emptyStatsAreZero() {
        RunStats stats = new RunStats();
        assertEquals(0, stats.requests());
        assertEquals(0, stats.errors());
        assertEquals(0, stats.p50Millis());
        assertEquals(0, stats.p99Millis());
        assertEquals(0.0, stats.requestsPerSecond(0), 0.0001);
        assertTrue(stats.summary(1000).contains("p50=0ms"));
    }

    @Test
    void nearestRankPercentileForSingleValue() {
        RunStats stats = new RunStats();
        stats.record(7_400_000L, true); // 7.4 ms rounds to 7 ms
        assertEquals(7, stats.p50Millis());
        assertEquals(7, stats.p99Millis());
    }
}
