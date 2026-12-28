package edu.netwatch.model;

public final class DeviceEnums {
    private DeviceEnums() {}

    public enum CommandStatus {
        PENDING,
        SENT,
        DONE,
        COMPLETED,
        FAILED
    }

    public enum CommandType {
        GET_STATUS,
        RESTART_SIMULATION
    }

    public enum DeviceStatus {
        ONLINE,
        OFFLINE,
        DISCONNECTED,
        DEGRADED,
        MAINTENANCE
    }
}