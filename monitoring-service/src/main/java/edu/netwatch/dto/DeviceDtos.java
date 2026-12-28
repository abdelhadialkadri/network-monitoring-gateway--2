package edu.netwatch.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class DeviceDtos {
    private DeviceDtos() {}

    public record RegisterRequest(
            @NotBlank @Size(max = 64) String deviceId,
            @NotBlank @Size(max = 100) String name
    ) {}

    public record RegisterResponse(String deviceId, String apiKey) {}

    public record ListItem(
            String id,
            String name,
            String status,
            Instant registeredAt,
            Instant lastSeen
    ) {}

    public record DetailResponse(
            String id,
            String name,
            String status,
            Instant registeredAt,
            Instant lastSeen,
            MeasurementDtos.LatestResponse latestMeasurement,
            CommandDtos.DetailResponse command
    ) {}
}
