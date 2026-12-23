package edu.netwatch.service.event;

import edu.netwatch.model.AlertRuleType;

public record AlertRaisedEvent(
        String deviceId,
        AlertRuleType rule,
        Double value
) {}