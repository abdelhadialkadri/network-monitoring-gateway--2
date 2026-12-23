package edu.netwatch.service;

import edu.netwatch.config.NetWatchProperties;
import edu.netwatch.model.AlertRuleType;
import edu.netwatch.model.Measurement;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class AlertRules {

    public record TriggeredRule(AlertRuleType rule, double value) {}

    private final NetWatchProperties properties;

    public AlertRules(NetWatchProperties properties) {
        this.properties = properties;
    }

    public List<TriggeredRule> evaluate(Measurement measurement) {
        List<TriggeredRule> triggered = new ArrayList<>();

        double cpuThreshold = properties.cpuThreshold() > 0 ? properties.cpuThreshold() : 85.0;
        double memThreshold = properties.memoryThreshold() > 0 ? properties.memoryThreshold() : 90.0;

        if (measurement.getCpuPercent() >= cpuThreshold) {
            triggered.add(new TriggeredRule(AlertRuleType.CPU_HIGH, measurement.getCpuPercent()));
        }
        if (measurement.getMemoryPercent() >= memThreshold) {
            triggered.add(new TriggeredRule(AlertRuleType.MEMORY_HIGH, measurement.getMemoryPercent()));
        }
        return triggered;
    }
}