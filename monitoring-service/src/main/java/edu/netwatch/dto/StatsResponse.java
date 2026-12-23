package edu.netwatch.dto;

import java.util.Map;

public record StatsResponse(
        Map<String, Long> devices,
        long measurements,
        long openAlerts,
        Map<String, Long> commands
) {}