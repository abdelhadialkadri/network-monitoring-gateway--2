package edu.netwatch.dto;

import java.time.Instant;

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