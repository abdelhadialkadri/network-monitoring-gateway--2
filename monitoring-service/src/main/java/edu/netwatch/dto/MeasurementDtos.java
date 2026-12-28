package edu.netwatch.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;

public final class MeasurementDtos {
    private MeasurementDtos() {}

    public record Request(
            Instant measuredAt,
            @NotNull @DecimalMin("0.0") @DecimalMax("100.0") Double cpuPercent,
            @NotNull @DecimalMin("0.0") @DecimalMax("100.0") Double memoryPercent,
            @NotNull @Min(0) Long bytesReceived,
            @NotNull @Min(0) Long bytesSent
    ) {}

    public record BatchRequest(
            @NotEmpty List<@Valid Request> measurements
    ) {}

    public record StoredResponse(int stored) {}

    public record LatestResponse(
            Long id,
            Instant measuredAt,
            double cpuPercent,
            double memoryPercent,
            long bytesReceived,
            long bytesSent
    ) {}

    public record HistoryItem(
            Long id,
            Instant measuredAt,
            double cpuPercent,
            double memoryPercent,
            long bytesReceived,
            long bytesSent
    ) {}
}
