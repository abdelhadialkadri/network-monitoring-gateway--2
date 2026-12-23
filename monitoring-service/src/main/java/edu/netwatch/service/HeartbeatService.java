package edu.netwatch.service;

import edu.netwatch.config.NetWatchProperties;
import edu.netwatch.model.Device;
import edu.netwatch.model.DeviceStatus;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.service.event.DeviceStatusEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    @Scheduled(fixedDelayString = "${netwatch.heartbeat-check-ms:15000}")
    @Transactional
    public void checkTimeouts() {
        Duration timeout = properties.heartbeatTimeout() != null && !properties.heartbeatTimeout().isZero()
                ? properties.heartbeatTimeout()
                : Duration.ofSeconds(45);
        Instant cutoff = Instant.now().minus(timeout);

        List<Device> timedOutDevices = deviceRepository.findTimedOutDevices(
                DeviceStatus.ONLINE,
                cutoff
        );

        for (Device device : timedOutDevices) {
            device.setStatus(DeviceStatus.OFFLINE);
            eventPublisher.publishEvent(
                    new DeviceStatusEvent(device.getId(), DeviceStatus.ONLINE, DeviceStatus.OFFLINE)
            );
            alertService.raiseOfflineAlert(device.getId());
        }
    }
}