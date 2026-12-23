package edu.netwatch.simulator;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetricsGeneratorTest {

    @Test
    void generatesValidRangesIncreasingBytesAndOccasionalSpikes() {
        MetricsGenerator generator = new MetricsGenerator();
        long previousReceived = -1;
        long previousSent = -1;
        boolean sawSpike = false;

        for (int i = 0; i < 2000; i++) {
            MetricsGenerator.Sample sample = generator.next();
            assertTrue(sample.cpuPercent() >= 0.0 && sample.cpuPercent() <= 100.0, "cpu out of range");
            assertTrue(sample.memoryPercent() >= 0.0 && sample.memoryPercent() <= 100.0, "memory out of range");
            assertTrue(sample.bytesReceived() > previousReceived, "bytesReceived must increase");
            assertTrue(sample.bytesSent() > previousSent, "bytesSent must increase");
            assertNotNull(Instant.parse(sample.measuredAt()));
            previousReceived = sample.bytesReceived();
            previousSent = sample.bytesSent();
            if (sample.cpuPercent() > 90.0 || sample.memoryPercent() > 90.0) {
                sawSpike = true;
            }
        }

        // 4000 draws with 2% spike probability: the chance of never spiking is about 10^-35.
        assertTrue(sawSpike, "expected at least one over-threshold spike in 2000 samples");
    }

    @Test
    void restartResetsCumulativeBytes() {
        MetricsGenerator generator = new MetricsGenerator();
        MetricsGenerator.Sample before = null;
        for (int i = 0; i < 100; i++) {
            before = generator.next();
        }
        assertTrue(before.bytesReceived() > 0);

        generator.restart();
        MetricsGenerator.Sample after = generator.next();
        assertTrue(after.bytesReceived() > 0 && after.bytesReceived() < before.bytesReceived());
        assertTrue(after.bytesSent() > 0 && after.bytesSent() < before.bytesSent());
    }
}
