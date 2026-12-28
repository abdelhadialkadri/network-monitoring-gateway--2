package edu.netwatch.service;

import edu.netwatch.config.NetWatchProperties;
import edu.netwatch.model.AlertRule;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class AlertRules {

    public record TriggeredRule(AlertRule rule, double value) {}

    private final NetWatchProperties properties;

    public AlertRules(NetWatchProperties properties) {
        this.properties = properties;
    }

    public List<TriggeredRule> evaluate(double cpuPercent, double memoryPercent) {
        List<TriggeredRule> triggered = new ArrayList<>(2);
        if (cpuPercent > properties.cpuThreshold()) {
            triggered.add(new TriggeredRule(AlertRule.CPU_HIGH, cpuPercent));
        }
        if (memoryPercent > properties.memoryThreshold()) {
            triggered.add(new TriggeredRule(AlertRule.MEMORY_HIGH, memoryPercent));
        }
        return triggered;
    }
}
