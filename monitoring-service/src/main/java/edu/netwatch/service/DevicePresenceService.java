package edu.netwatch.service;

import edu.netwatch.exception.ApiExceptions;

import edu.netwatch.model.Device;
import edu.netwatch.model.DeviceStatus;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.service.event.DeviceStatusEvent;
import java.time.Instant;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

        DeviceStatus previousStatus = device.getStatus();
        device.setLastSeen(Instant.now());

        if (previousStatus != DeviceStatus.ONLINE) {
            device.setStatus(DeviceStatus.ONLINE);
            eventPublisher.publishEvent(
                    new DeviceStatusEvent(deviceId, previousStatus.name(), DeviceStatus.ONLINE.name())
            );
        }

        return deviceRepository.save(device);
    }
}
