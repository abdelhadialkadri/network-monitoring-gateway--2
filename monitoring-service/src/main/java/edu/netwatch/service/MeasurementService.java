package edu.netwatch.service;

import edu.netwatch.config.NetWatchProperties;
import edu.netwatch.dto.MeasurementBatchRequest;
import edu.netwatch.dto.MeasurementRequest;
import edu.netwatch.exception.ResourceNotFoundException;
import edu.netwatch.model.Device;
import edu.netwatch.model.DeviceStatus;
import edu.netwatch.model.Measurement;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.repository.MeasurementRepository;
import edu.netwatch.service.event.DeviceStatusEvent;
import java.time.Instant;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MeasurementService {

    private final DeviceRepository deviceRepository;
    private final MeasurementRepository measurementRepository;
    private final AlertService alertService;
    private final NetWatchProperties properties;
    private final ApplicationEventPublisher eventPublisher;

    public MeasurementService(
            DeviceRepository deviceRepository,
            MeasurementRepository measurementRepository,
            AlertService alertService,
            NetWatchProperties properties,
            ApplicationEventPublisher eventPublisher
    ) {
        this.deviceRepository = deviceRepository;
        this.measurementRepository = measurementRepository;
        this.alertService = alertService;
        this.properties = properties;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public Measurement recordSingle(String deviceId, MeasurementRequest request) {
        Device device = findAndTouchDevice(deviceId, request.measuredAt());
        Measurement saved = measurementRepository.save(toEntity(device.getId(), request));
        alertService.evaluateMeasurement(saved);
        return saved;
    }

    @Transactional
    public int recordBatch(String deviceId, MeasurementBatchRequest request) {
        int maxBatch = properties.maxBatchSize() > 0 ? properties.maxBatchSize() : 100;
        if (request.measurements().size() > maxBatch) {
            throw new IllegalArgumentException("Batch size exceeds maximum of " + maxBatch);
        }

        Instant latestTime = request.measurements().stream()
                .map(MeasurementRequest::measuredAt)
                .max(Instant::compareTo)
                .orElse(Instant.now());

        Device device = findAndTouchDevice(deviceId, latestTime);
        List<Measurement> entities = request.measurements().stream()
                .map(req -> toEntity(device.getId(), req))
                .toList();

        List<Measurement> saved = measurementRepository.saveAll(entities);
        if (!saved.isEmpty()) {
            alertService.evaluateMeasurement(saved.get(saved.size() - 1));
        }
        return saved.size();
    }

    private Device findAndTouchDevice(String deviceId, Instant measuredAt) {
        Device device = deviceRepository.findById(deviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not found: " + deviceId));

        DeviceStatus previous = device.getStatus();
        if (device.getLastSeen() == null || measuredAt.isAfter(device.getLastSeen())) {
            device.setLastSeen(measuredAt);
        }
        if (previous != DeviceStatus.ONLINE) {
            device.setStatus(DeviceStatus.ONLINE);
            eventPublisher.publishEvent(
                    new DeviceStatusEvent(deviceId, previous, DeviceStatus.ONLINE)
            );
        }
        return device;
    }

    private Measurement toEntity(String deviceId, MeasurementRequest req) {
        Measurement m = new Measurement();
        m.setDeviceId(deviceId);
        m.setMeasuredAt(req.measuredAt());
        m.setCpuPercent(req.cpuPercent());
        m.setMemoryPercent(req.memoryPercent());
        m.setBytesReceived(req.bytesReceived());
        m.setBytesSent(req.bytesSent());
        return m;
    }
}