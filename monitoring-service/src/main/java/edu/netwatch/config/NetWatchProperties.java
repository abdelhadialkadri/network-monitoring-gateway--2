package edu.netwatch.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "netwatch")
public record NetWatchProperties(
        Duration heartbeatTimeout,
        Duration heartbeatCheckInterval,
        double cpuThreshold,
        double memoryThreshold,
        long slowMs,
        int maxBatchSize,
        int maxHistoryLimit,
        int defaultHistoryLimit
) {}
