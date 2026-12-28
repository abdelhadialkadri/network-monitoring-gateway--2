package edu.netwatch.service.event;

public record DeviceStatusEvent(String deviceId, String from, String to) {}
