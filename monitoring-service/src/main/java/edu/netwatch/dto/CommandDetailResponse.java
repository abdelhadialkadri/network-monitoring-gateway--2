package edu.netwatch.dto;

import java.time.Instant;

public record CommandDetailResponse(
        Long commandId,
        String command,
        String status,
        Instant createdAt
) {}