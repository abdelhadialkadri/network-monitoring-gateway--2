package edu.netwatch.dto;

import java.time.Instant;

public record DeviceListItemResponse(
        String id,
        String name,
        String status,
        Instant registeredAt,
        Instant lastSeen
) {}