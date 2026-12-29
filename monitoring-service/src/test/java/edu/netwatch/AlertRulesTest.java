package edu.netwatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.netwatch.config.NetWatchProperties;
import edu.netwatch.model.AlertRule;
import edu.netwatch.service.AlertRules;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class AlertRulesTest {

    private AlertRules rulesWith(double cpuThreshold, double memThreshold) {
        NetWatchProperties props = new NetWatchProperties(
                Duration.ofSeconds(30),
                Duration.ofSeconds(10),
                cpuThreshold,
                memThreshold,
                500L,
                100,
                500,
                100
        );
        return new AlertRules(props);
    }

    @Test
    void belowAndEqualThresholdsProduceNoAlerts() {
        AlertRules rules = rulesWith(90.0, 85.0);

        assertTrue(rules.evaluate(50.0, 50.0).isEmpty());
        assertTrue(rules.evaluate(90.0, 85.0).isEmpty());
    }

    @Test
    void strictlyAboveThresholdsTriggerExpectedRules() {
        AlertRules rules = rulesWith(80.0, 75.0);

        List<AlertRules.TriggeredRule> cpuOnly = rules.evaluate(80.1, 75.0);
        assertEquals(1, cpuOnly.size());
        assertEquals(AlertRule.CPU_HIGH, cpuOnly.get(0).rule());

        List<AlertRules.TriggeredRule> memOnly = rules.evaluate(80.0, 75.1);
        assertEquals(1, memOnly.size());
        assertEquals(AlertRule.MEMORY_HIGH, memOnly.get(0).rule());

        List<AlertRules.TriggeredRule> both = rules.evaluate(95.0, 92.0);
        assertEquals(2, both.size());
    }
}

