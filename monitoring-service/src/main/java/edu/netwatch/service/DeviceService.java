package edu.netwatch.service;

import edu.netwatch.dto.RegisterDeviceRequest;
import edu.netwatch.dto.RegisterDeviceResponse;
import edu.netwatch.exception.ConflictException;
import edu.netwatch.exception.ResourceNotFoundException;
import edu.netwatch.model.Device;
import edu.netwatch.model.DeviceStatus;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.security.ApiKeyHasher;
import edu.netwatch.service.event.DeviceStatusEvent;
import java.time.Instant;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeviceService {

    private final DeviceRepository deviceRepository;
    private final ApiKeyHasher apiKeyHasher;
    private final ApplicationEventPublisher eventPublisher;

    public DeviceService(
            DeviceRepository deviceRepository,
            ApiKeyHasher apiKeyHasher,
            ApplicationEventPublisher eventPublisher
    ) {
        this.deviceRepository = deviceRepository;
        this.apiKeyHasher = apiKeyHasher;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public RegisterDeviceResponse register(RegisterDeviceRequest request) {
        if (deviceRepository.existsById(request.deviceId())) {
            throw new ConflictException("Device already registered: " + request.deviceId());
        }

        String rawApiKey = apiKeyHasher.generateKey();
        String hashedKey = apiKeyHasher.hash(rawApiKey);

        Device device = new Device();
        device.setId(request.deviceId());
        device.setName(request.name());
        device.setApiKeyHash(hashedKey);
        device.setStatus(DeviceStatus.ONLINE);
        device.setRegisteredAt(Instant.now());
        device.setLastSeen(Instant.now());

        deviceRepository.save(device);
        return new RegisterDeviceResponse(device.getId(), rawApiKey);
    }

    @Transactional
    public void heartbeat(String deviceId) {
        Device device = findDevice(deviceId);
        DeviceStatus previous = device.getStatus();
        device.setLastSeen(Instant.now());

        if (previous == DeviceStatus.OFFLINE) {
            device.setStatus(DeviceStatus.ONLINE);
            eventPublisher.publishEvent(
                    new DeviceStatusEvent(deviceId, DeviceStatus.OFFLINE, DeviceStatus.ONLINE)
            );
        }
    }

    @Transactional
    public void disconnect(String deviceId) {
        Device device = findDevice(deviceId);
        DeviceStatus previous = device.getStatus();
        device.setLastSeen(Instant.now());

        if (previous != DeviceStatus.DISCONNECTED) {
            device.setStatus(DeviceStatus.DISCONNECTED);
            eventPublisher.publishEvent(
                    new DeviceStatusEvent(deviceId, previous, DeviceStatus.DISCONNECTED)
            );
        }
    }

    private Device findDevice(String deviceId) {
        return deviceRepository.findById(deviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not found: " + deviceId));
    }
}