package edu.netwatch.service;

import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;


import java.security.SecureRandom;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import java.util.Base64;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.dto.CommandDtos;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.dto.DeviceDtos;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.dto.MeasurementDtos;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.model.Device;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.model.Measurement;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.repository.AlertRepository;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.repository.MeasurementRepository;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.security.ApiKeyHasher;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import java.time.Instant;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import java.util.List;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import java.util.Locale;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import org.springframework.context.ApplicationEventPublisher;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.event.MonitoringEvents;
import edu.netwatch.model.DeviceEnums;
import org.springframework.dao.DataIntegrityViolationException;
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
public class DeviceService {

    private final DeviceRepository deviceRepository;
    private final MeasurementRepository measurementRepository;
    private final AlertRepository alertRepository;
    private final DevicePresenceService presenceService;
    private final ApiKeyHasher apiKeyHasher;
    private final ApplicationEventPublisher eventPublisher;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Base64.Encoder URL_SAFE_NO_PAD = Base64.getUrlEncoder().withoutPadding();
    public DeviceService(
            DeviceRepository deviceRepository,
            MeasurementRepository measurementRepository,
            AlertRepository alertRepository,
            DevicePresenceService presenceService,
            ApiKeyHasher apiKeyHasher,
            ApplicationEventPublisher eventPublisher
    ) {
        this.deviceRepository = deviceRepository;
        this.measurementRepository = measurementRepository;
        this.alertRepository = alertRepository;
        this.presenceService = presenceService;
        this.apiKeyHasher = apiKeyHasher;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public DeviceDtos.RegisterResponse register(DeviceDtos.RegisterRequest request) {
        String deviceId = request.deviceId().trim();
        if (deviceRepository.existsById(deviceId)) {
            throw new ApiExceptions.ConflictException("Device already exists: " + deviceId);
        }

        Instant now = Instant.now();
        byte[] keyBytes = new byte[32];
        SECURE_RANDOM.nextBytes(keyBytes);
        String rawApiKey = URL_SAFE_NO_PAD.encodeToString(keyBytes);        String apiKeyHash = apiKeyHasher.hash(rawApiKey);

        Device device = new Device();
        device.setId(deviceId);
        device.setName(request.name().trim());
        device.setApiKeyHash(apiKeyHash);
        device.setStatus(DeviceEnums.DeviceStatus.ONLINE);
        device.setRegisteredAt(now);
        device.setLastSeen(now);

        try {
            deviceRepository.saveAndFlush(device);
        } catch (DataIntegrityViolationException ex) {
            throw new ApiExceptions.ConflictException("Device already exists: " + deviceId);
        }

        return new DeviceDtos.RegisterResponse(deviceId, rawApiKey);
    }

    @Transactional
    public void heartbeat(String deviceId) {
        presenceService.touch(deviceId);
    }

    @Transactional
    public void disconnect(String deviceId) {
        Device device = deviceRepository.findById(deviceId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFoundException("Device not found: " + deviceId));

        DeviceEnums.DeviceStatus previousStatus = device.getStatus();
        device.setLastSeen(Instant.now());

        if (previousStatus != DeviceEnums.DeviceStatus.DISCONNECTED) {
            device.setStatus(DeviceEnums.DeviceStatus.DISCONNECTED);
            deviceRepository.save(device);
            eventPublisher.publishEvent(
                    new MonitoringEvents.DeviceStatusEvent(deviceId, previousStatus.name(), DeviceEnums.DeviceStatus.DISCONNECTED.name())
            );
        } else {
            deviceRepository.save(device);
        }
    }

    @Transactional(readOnly = true)
    public List<DeviceDtos.ListItem> listDevices(String statusParam) {
        List<Device> devices;
        if (statusParam == null || statusParam.isBlank()) {
            devices = deviceRepository.findAllByOrderByRegisteredAtDescIdDesc();
        } else {
            DeviceEnums.DeviceStatus status = parseStatus(statusParam);
            devices = deviceRepository.findByStatusOrderByRegisteredAtDescIdDesc(status);
        }

        return devices.stream()
                .map(d -> new DeviceDtos.ListItem(
                        d.getId(),
                        d.getName(),
                        d.getStatus().name(),
                        d.getRegisteredAt(),
                        d.getLastSeen()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public DeviceDtos.DetailResponse getDeviceDetail(String deviceId) {
        Device device = deviceRepository.findById(deviceId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFoundException("Device not found: " + deviceId));

        MeasurementDtos.LatestResponse latest = measurementRepository
                .findTopByDeviceIdOrderByMeasuredAtDescIdDesc(deviceId)
                .map(this::toLatestMeasurement)
                .orElse(null);

        CommandDtos.DetailResponse command = null;
        if (device.getCommandId() != null && device.getCommandType() != null && device.getCommandStatus() != null) {
            command = new CommandDtos.DetailResponse(
                    device.getCommandId(),
                    device.getCommandType().name(),
                    device.getCommandStatus().name(),
                    device.getCommandCreatedAt()
            );
        }

        return new DeviceDtos.DetailResponse(
                device.getId(),
                device.getName(),
                device.getStatus().name(),
                device.getRegisteredAt(),
                device.getLastSeen(),
                latest,
                command
        );
    }

    @Transactional
    public void deleteDevice(String deviceId) {
        if (!deviceRepository.existsById(deviceId)) {
            throw new ApiExceptions.ResourceNotFoundException("Device not found: " + deviceId);
        }
        alertRepository.deleteByDeviceId(deviceId);
        measurementRepository.deleteByDeviceId(deviceId);
        deviceRepository.deleteById(deviceId);
    }

    private DeviceEnums.DeviceStatus parseStatus(String raw) {
        try {
            return DeviceEnums.DeviceStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid device status: " + raw);
        }
    }

    private MeasurementDtos.LatestResponse toLatestMeasurement(Measurement m) {
        return new MeasurementDtos.LatestResponse(
                m.getId(),
                m.getMeasuredAt(),
                m.getCpuPercent(),
                m.getMemoryPercent(),
                m.getBytesReceived(),
                m.getBytesSent()
        );
    }
}
