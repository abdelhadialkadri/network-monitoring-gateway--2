package edu.netwatch.service;

import edu.netwatch.config.NetWatchProperties;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceStatus;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.service.event.MonitoringEvents;
import java.time.Duration;
import edu.netwatch.service.event.MonitoringEvents;
import java.time.Instant;
import edu.netwatch.service.event.MonitoringEvents;
import java.util.List;
import edu.netwatch.service.event.MonitoringEvents;
import org.springframework.context.ApplicationEventPublisher;
import edu.netwatch.service.event.MonitoringEvents;
import org.springframework.scheduling.annotation.Scheduled;
import edu.netwatch.service.event.MonitoringEvents;
import org.springframework.stereotype.Service;
import edu.netwatch.service.event.MonitoringEvents;
import org.springframework.transaction.annotation.Transactional;
import edu.netwatch.service.event.MonitoringEvents;

@Service
public class HeartbeatService {

    private final DeviceRepository deviceRepository;
    private final AlertService alertService;
    private final NetWatchProperties properties;
    private final ApplicationEventPublisher eventPublisher;

    public HeartbeatService(
            DeviceRepository deviceRepository,
            AlertService alertService,
            NetWatchProperties properties,
            ApplicationEventPublisher eventPublisher
    ) {
        this.deviceRepository = deviceRepository;
        this.alertService = alertService;
        this.properties = properties;
        this.eventPublisher = eventPublisher;
    }

    @Scheduled(fixedDelayString = "${netwatch.heartbeat-check-interval}")
    @Transactional
    public void checkTimeouts() {
        Duration timeout = properties.heartbeatTimeout();
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            return;
        }

        Instant cutoff = Instant.now().minus(timeout);
        List<String> timedOutIds = deviceRepository.findTimedOutDeviceIds(DeviceStatus.ONLINE, cutoff);

        for (String deviceId : timedOutIds) {
            int updated = deviceRepository.markOfflineAtomic(
                    deviceId,
                    DeviceStatus.ONLINE,
                    DeviceStatus.OFFLINE,
                    cutoff
            );
            if (updated == 1) {
                eventPublisher.publishEvent(
                        new MonitoringEvents.DeviceStatusEvent(deviceId, DeviceStatus.ONLINE.name(), DeviceStatus.OFFLINE.name())
                );
                alertService.raiseOfflineAlert(deviceId);
            }
        }
    }
}
