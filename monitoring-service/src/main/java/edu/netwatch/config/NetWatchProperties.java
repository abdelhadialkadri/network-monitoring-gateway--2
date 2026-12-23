package edu.netwatch.config;

import java.time.Duration;
import java.util.List;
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
        JwtProperties jwt,
        List<UserProperties> users
) {
    public record JwtProperties(String secret, Duration expiresIn) {}

    public record UserProperties(String username, String password, String role) {}
}