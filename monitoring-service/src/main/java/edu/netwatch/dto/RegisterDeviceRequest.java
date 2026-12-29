package edu.netwatch.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterDeviceRequest(
        @NotBlank @Size(max = 64)
        @Pattern(regexp = "[A-Za-z0-9_-]+")
        String deviceId,
        @NotBlank @Size(max = 100) String name
) {}