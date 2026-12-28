package edu.netwatch.service.event;

public record AlertRaisedEvent(String deviceId, String rule, Double value) {}
