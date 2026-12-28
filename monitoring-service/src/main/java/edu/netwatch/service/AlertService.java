package edu.netwatch.service;

import edu.netwatch.dto.MonitoringDtos;
import edu.netwatch.exception.ConflictException;
import edu.netwatch.exception.ResourceNotFoundException;
import edu.netwatch.model.Alert;
import edu.netwatch.model.AlertRule;
import edu.netwatch.repository.AlertRepository;
import edu.netwatch.service.event.AlertRaisedEvent;
import jakarta.persistence.OptimisticLockException;
import java.time.Instant;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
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
    public void evaluateMeasurement(
            String deviceId,
            Instant measuredAt,
            double cpuPercent,
            double memoryPercent
    ) {
        Instant raisedAt = measuredAt != null ? measuredAt : Instant.now();
        for (AlertRules.TriggeredRule triggered : alertRules.evaluate(cpuPercent, memoryPercent)) {
            createAndPublish(deviceId, triggered.rule(), triggered.value(), raisedAt);
        }
    }

    @Transactional
    public void raiseOfflineAlert(String deviceId) {
        createAndPublish(deviceId, AlertRule.DEVICE_OFFLINE, null, Instant.now());
    }

    @Transactional(readOnly = true)
    public List<MonitoringDtos.AlertResponse> listAlerts(boolean openOnly) {
        List<Alert> alerts = openOnly
                ? alertRepository.findByAcknowledgedFalseOrderByRaisedAtDesc()
                : alertRepository.findAllByOrderByRaisedAtDesc();
        return alerts.stream().map(this::toResponse).toList();
    }

    @Transactional
    public MonitoringDtos.AlertResponse acknowledge(Long alertId, String acknowledgedBy) {
        Alert alert = alertRepository.findById(alertId)
                .orElseThrow(() -> new ResourceNotFoundException("Alert not found: " + alertId));

        if (alert.isAcknowledged()) {
            throw new ConflictException("Alert already acknowledged: " + alertId);
        }

        alert.setAcknowledged(true);
        alert.setAcknowledgedBy(acknowledgedBy);
        alert.setAcknowledgedAt(Instant.now());

        try {
            Alert saved = alertRepository.saveAndFlush(alert);
            return toResponse(saved);
        } catch (ObjectOptimisticLockingFailureException | OptimisticLockException ex) {
            throw new ConflictException("Alert was modified concurrently; please retry");
        }
    }

    private void createAndPublish(String deviceId, AlertRule rule, Double value, Instant raisedAt) {
        Alert alert = new Alert();
        alert.setDeviceId(deviceId);
        alert.setRule(rule);
        alert.setValue(value);
        alert.setRaisedAt(raisedAt);
        alert.setAcknowledged(false);

        Alert saved = alertRepository.saveAndFlush(alert);
        eventPublisher.publishEvent(new AlertRaisedEvent(deviceId, rule.name(), saved.getValue()));
    }

    private MonitoringDtos.AlertResponse toResponse(Alert alert) {
        return new MonitoringDtos.AlertResponse(
                alert.getId(),
                alert.getDeviceId(),
                alert.getRule().name(),
                alert.getValue(),
                alert.getRaisedAt(),
                alert.isAcknowledged(),
                alert.getAcknowledgedBy(),
                alert.getAcknowledgedAt()
        );
    }
}

