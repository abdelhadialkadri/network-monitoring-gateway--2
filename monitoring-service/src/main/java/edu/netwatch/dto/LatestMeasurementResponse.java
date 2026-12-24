package edu.netwatch.dto;

import java.time.Instant;

public record LatestMeasurementResponse(
        Long id,
        Instant measuredAt,
        double cpuPercent,
        double memoryPercent,
        long bytesReceived,
        long bytesSent
) {}