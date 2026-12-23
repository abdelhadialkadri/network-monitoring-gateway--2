package edu.netwatch.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterDeviceRequest(
        @NotBlank @Size(max = 64) String deviceId,
        @NotBlank @Size(max = 100) String name
) {}