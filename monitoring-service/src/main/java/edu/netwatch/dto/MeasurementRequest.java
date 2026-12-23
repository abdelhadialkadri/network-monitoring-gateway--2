package edu.netwatch.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record MeasurementRequest(
        @NotNull Instant measuredAt,
        @DecimalMin("0.0") @DecimalMax("100.0") double cpuPercent,
        @DecimalMin("0.0") @DecimalMax("100.0") double memoryPercent,
        @Min(0) long bytesReceived,
        @Min(0) long bytesSent
) {}