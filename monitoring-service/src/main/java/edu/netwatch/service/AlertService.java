package edu.netwatch.service;

import edu.netwatch.exception.ResourceNotFoundException;
import edu.netwatch.model.Alert;
import edu.netwatch.model.AlertRuleType;
import edu.netwatch.model.Measurement;
import edu.netwatch.repository.AlertRepository;
import edu.netwatch.service.event.AlertRaisedEvent;
import java.time.Instant;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AlertService {

    private final AlertRepository alertRepository;
    private final AlertRules alertRules;
    private final ApplicationEventPublisher eventPublisher;

    public AlertService(
            AlertRepository alertRepository,
            AlertRules alertRules,
            ApplicationEventPublisher eventPublisher
    ) {
        this.alertRepository = alertRepository;
        this.alertRules = alertRules;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public void evaluateMeasurement(Measurement measurement) {
        for (AlertRules.TriggeredRule rule : alertRules.evaluate(measurement)) {
            raiseIfNotActive(measurement.getDeviceId(), rule.rule(), rule.value());
        }
    }

    @Transactional
    public void raiseOfflineAlert(String deviceId) {
        raiseIfNotActive(deviceId, AlertRuleType.DEVICE_OFFLINE, null);
    }

    @Transactional(readOnly = true)
    public List<Alert> getUnacknowledgedAlerts() {
        return alertRepository.findByAcknowledgedFalseOrderByRaisedAtDesc();
    }

    @Transactional
    public Alert acknowledge(Long alertId, String acknowledgedBy) {
        Alert alert = alertRepository.findById(alertId)
                .orElseThrow(() -> new ResourceNotFoundException("Alert not found: " + alertId));

        if (!alert.isAcknowledged()) {
            alert.setAcknowledged(true);
            alert.setAcknowledgedBy(acknowledgedBy);
            alert.setAcknowledgedAt(Instant.now());
        }
        return alertRepository.save(alert);
    }

    private void raiseIfNotActive(String deviceId, AlertRuleType rule, Double value) {
        if (alertRepository.existsByDeviceIdAndRuleAndAcknowledgedFalse(deviceId, rule)) {
            return;
        }
        Alert alert = new Alert();
        alert.setDeviceId(deviceId);
        alert.setRule(rule);
        alert.setValue(value);
        alert.setRaisedAt(Instant.now());
        alert.setAcknowledged(false);

        alertRepository.save(alert);
        eventPublisher.publishEvent(new AlertRaisedEvent(deviceId, rule, value));
    }
}