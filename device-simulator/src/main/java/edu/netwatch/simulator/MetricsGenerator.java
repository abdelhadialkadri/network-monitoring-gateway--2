package edu.netwatch.simulator;

import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Generates random metrics for one simulated device.
 * CPU/memory are usually normal (5..80%) with a small chance (0.5% per metric) of a spike above
 * 90% so alerts still occur without flooding the live feed, and cumulative byte counters only
 * increase until {@link #restart()}.
 */
public final class MetricsGenerator {

    public record Sample(double cpuPercent, double memoryPercent, long bytesReceived, long bytesSent, String measuredAt) {
    }

    private static final double SPIKE_PROBABILITY = 0.005;

    private long bytesReceived;
    private long bytesSent;

    public Sample next() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double cpu = nextPercent(random);
        double memory = nextPercent(random);
        bytesReceived += random.nextLong(500, 20_001);
        bytesSent += random.nextLong(1_000, 50_001);
        return new Sample(roundOneDecimal(cpu), roundOneDecimal(memory), bytesReceived, bytesSent, Instant.now().toString());
    }

    /** Resets the cumulative byte counters (used by the RESTART_SIMULATION command). */
    public void restart() {
        bytesReceived = 0;
        bytesSent = 0;
    }

    private static double nextPercent(ThreadLocalRandom random) {
        if (random.nextDouble() < SPIKE_PROBABILITY) {
            // Strictly above the default threshold of 90, never above 100.
            return 90.1 + random.nextDouble() * 9.9;
        }
        return 5.0 + random.nextDouble() * 75.0;
    }

    private static double roundOneDecimal(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
