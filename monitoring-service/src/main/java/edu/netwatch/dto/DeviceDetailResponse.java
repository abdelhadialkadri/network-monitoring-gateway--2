package edu.netwatch.dto;

import java.time.Instant;

public record DeviceDetailResponse(
        String id,
        String name,
        String status,
        Instant registeredAt,
        Instant lastSeen,
        LatestMeasurementResponse latestMeasurement,
        CommandDetailResponse command
) {}