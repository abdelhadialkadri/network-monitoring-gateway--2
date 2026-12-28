package edu.netwatch.service;

import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;

import edu.netwatch.model.Device;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import java.time.Instant;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import org.springframework.context.ApplicationEventPublisher;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import org.springframework.stereotype.Service;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import org.springframework.transaction.annotation.Transactional;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;

@Service
public class DevicePresenceService {

    private final DeviceRepository deviceRepository;
    private final ApplicationEventPublisher eventPublisher;

    public DevicePresenceService(
            DeviceRepository deviceRepository,
            ApplicationEventPublisher eventPublisher
    ) {
        this.deviceRepository = deviceRepository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public Device touch(String deviceId) {
        Device device = deviceRepository.findById(deviceId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFoundException("Device not found: " + deviceId));

        DeviceEnums.DeviceStatus previousStatus = device.getStatus();
        device.setLastSeen(Instant.now());

        if (previousStatus != DeviceEnums.DeviceStatus.ONLINE) {
            device.setStatus(DeviceEnums.DeviceStatus.ONLINE);
            eventPublisher.publishEvent(
                    new MonitoringEvents.DeviceStatusEvent(deviceId, previousStatus.name(), DeviceEnums.DeviceStatus.ONLINE.name())
            );
        }

        return deviceRepository.save(device);
    }
}
