package edu.netwatch.service;


import java.security.SecureRandom;
import java.util.Base64;
import edu.netwatch.dto.CommandDetailResponse;
import edu.netwatch.dto.DeviceDetailResponse;
import edu.netwatch.dto.DeviceListItemResponse;
import edu.netwatch.dto.LatestMeasurementResponse;
import edu.netwatch.dto.RegisterDeviceRequest;
import edu.netwatch.dto.RegisterDeviceResponse;
import edu.netwatch.exception.ConflictException;
import edu.netwatch.exception.ResourceNotFoundException;
import edu.netwatch.model.Device;
import edu.netwatch.model.DeviceStatus;
import edu.netwatch.model.Measurement;
import edu.netwatch.repository.AlertRepository;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.repository.MeasurementRepository;
import edu.netwatch.security.ApiKeyHasher;
import edu.netwatch.service.event.DeviceStatusEvent;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    public RegisterDeviceResponse register(RegisterDeviceRequest request) {
        String deviceId = request.deviceId().trim();
        if (deviceRepository.existsById(deviceId)) {
            throw new ConflictException("Device already exists: " + deviceId);
        }

        Instant now = Instant.now();
        byte[] keyBytes = new byte[32];
        SECURE_RANDOM.nextBytes(keyBytes);
        String rawApiKey = URL_SAFE_NO_PAD.encodeToString(keyBytes);        String apiKeyHash = apiKeyHasher.hash(rawApiKey);

        Device device = new Device();
        device.setId(deviceId);
        device.setName(request.name().trim());
        device.setApiKeyHash(apiKeyHash);
        device.setStatus(DeviceStatus.ONLINE);
        device.setRegisteredAt(now);
        device.setLastSeen(now);

        try {
            deviceRepository.saveAndFlush(device);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Device already exists: " + deviceId);
        }

        return new RegisterDeviceResponse(deviceId, rawApiKey);
    }

    @Transactional
    public void heartbeat(String deviceId) {
        presenceService.touch(deviceId);
    }

    @Transactional
    public void disconnect(String deviceId) {
        Device device = deviceRepository.findById(deviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not found: " + deviceId));

        DeviceStatus previousStatus = device.getStatus();
        device.setLastSeen(Instant.now());

        if (previousStatus != DeviceStatus.DISCONNECTED) {
            device.setStatus(DeviceStatus.DISCONNECTED);
            deviceRepository.save(device);
            eventPublisher.publishEvent(
                    new DeviceStatusEvent(deviceId, previousStatus.name(), DeviceStatus.DISCONNECTED.name())
            );
        } else {
            deviceRepository.save(device);
        }
    }

    @Transactional(readOnly = true)
    public List<DeviceListItemResponse> listDevices(String statusParam) {
        List<Device> devices;
        if (statusParam == null || statusParam.isBlank()) {
            devices = deviceRepository.findAllByOrderByRegisteredAtDescIdDesc();
        } else {
            DeviceStatus status = parseStatus(statusParam);
            devices = deviceRepository.findByStatusOrderByRegisteredAtDescIdDesc(status);
        }

        return devices.stream()
                .map(d -> new DeviceListItemResponse(
                        d.getId(),
                        d.getName(),
                        d.getStatus().name(),
                        d.getRegisteredAt(),
                        d.getLastSeen()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public DeviceDetailResponse getDeviceDetail(String deviceId) {
        Device device = deviceRepository.findById(deviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not found: " + deviceId));

        LatestMeasurementResponse latest = measurementRepository
                .findTopByDeviceIdOrderByMeasuredAtDescIdDesc(deviceId)
                .map(this::toLatestMeasurement)
                .orElse(null);

        CommandDetailResponse command = null;
        if (device.getCommandId() != null && device.getCommandType() != null && device.getCommandStatus() != null) {
            command = new CommandDetailResponse(
                    device.getCommandId(),
                    device.getCommandType().name(),
                    device.getCommandStatus().name(),
                    device.getCommandCreatedAt()
            );
        }

        return new DeviceDetailResponse(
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
            throw new ResourceNotFoundException("Device not found: " + deviceId);
        }
        alertRepository.deleteByDeviceId(deviceId);
        measurementRepository.deleteByDeviceId(deviceId);
        deviceRepository.deleteById(deviceId);
    }

    private DeviceStatus parseStatus(String raw) {
        try {
            return DeviceStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid device status: " + raw);
        }
    }

    private LatestMeasurementResponse toLatestMeasurement(Measurement m) {
        return new LatestMeasurementResponse(
                m.getId(),
                m.getMeasuredAt(),
                m.getCpuPercent(),
                m.getMemoryPercent(),
                m.getBytesReceived(),
                m.getBytesSent()
        );
    }
}