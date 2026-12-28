package edu.netwatch.service.event;

public final class MonitoringEvents {
    private MonitoringEvents() {}

    public record AlertRaisedEvent(
            String deviceId,
            String rule,
            Double value
    ) {}

    public record CommandDoneEvent(
            String deviceId,
            long commandId,
            String status
    ) {}

    public record DeviceStatusEvent(
            String deviceId,
            String from,
            String to
    ) {}
}