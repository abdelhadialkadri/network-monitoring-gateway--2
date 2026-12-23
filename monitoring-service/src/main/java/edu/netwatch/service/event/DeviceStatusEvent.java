package edu.netwatch.service.event;

import edu.netwatch.model.DeviceStatus;

public record DeviceStatusEvent(
        String deviceId,
        DeviceStatus from,
        DeviceStatus to
) {}