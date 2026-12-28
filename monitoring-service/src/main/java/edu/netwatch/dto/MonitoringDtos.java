package edu.netwatch.dto;

import java.time.Instant;
import java.util.Map;

public final class MonitoringDtos {
    private MonitoringDtos() {}

    public record AlertResponse(
            Long id,
            String deviceId,
            String rule,
            Double value,
            Instant raisedAt,
            boolean acknowledged,
            String acknowledgedBy,
            Instant acknowledgedAt
    ) {}

    public record StatsResponse(
            Map<String, Long> devices,
            long measurements,
            long openAlerts,
            Map<String, Long> commands
    ) {}
}
