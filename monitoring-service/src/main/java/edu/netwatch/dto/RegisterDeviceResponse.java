package edu.netwatch.dto;

public record RegisterDeviceResponse(
        String deviceId,
        String apiKey
) {}