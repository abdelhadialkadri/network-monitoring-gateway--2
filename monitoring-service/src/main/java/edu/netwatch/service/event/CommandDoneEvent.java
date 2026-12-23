package edu.netwatch.service.event;

public record CommandDoneEvent(
        String deviceId,
        long commandId,
        String status
) {}