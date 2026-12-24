package edu.netwatch.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record MeasurementRequest(
        Instant measuredAt,
        @NotNull @DecimalMin("0.0") @DecimalMax("100.0") Double cpuPercent,
        @NotNull @DecimalMin("0.0") @DecimalMax("100.0") Double memoryPercent,
        @NotNull @Min(0) Long bytesReceived,
        @NotNull @Min(0) Long bytesSent
) {}