package edu.netwatch.service;

import edu.netwatch.exception.ApiExceptions;

import edu.netwatch.config.NetWatchProperties;
import edu.netwatch.dto.MeasurementDtos;
import edu.netwatch.model.Measurement;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.repository.MeasurementRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MeasurementService {

    private static final int DEFAULT_HISTORY_LIMIT = 100;

    private final MeasurementRepository measurementRepository;
    private final DeviceRepository deviceRepository;
    private final DevicePresenceService presenceService;
    private final AlertService alertService;
    private final NetWatchProperties properties;

    public MeasurementService(
            MeasurementRepository measurementRepository,
            DeviceRepository deviceRepository,
            DevicePresenceService presenceService,
            AlertService alertService,
            NetWatchProperties properties
    ) {
        this.measurementRepository = measurementRepository;
        this.deviceRepository = deviceRepository;
        this.presenceService = presenceService;
        this.alertService = alertService;
        this.properties = properties;
    }

    @Transactional
    public int recordSingle(String deviceId, MeasurementDtos.Request request) {
        validateRequest(request);
        presenceService.touch(deviceId);

        Instant now = Instant.now();
        Measurement entity = toEntity(deviceId, request, now);
        Measurement saved = measurementRepository.save(entity);

        alertService.evaluateMeasurement(
                deviceId,
                saved.getMeasuredAt(),
                saved.getCpuPercent(),
                saved.getMemoryPercent()
        );
        return 1;
    }

    @Transactional
    public int recordBatch(String deviceId, MeasurementDtos.BatchRequest request) {
        if (request == null || request.measurements() == null || request.measurements().isEmpty()) {
            throw new IllegalArgumentException("measurements must not be empty");
        }
        int maxBatchSize = properties.maxBatchSize() > 0 ? properties.maxBatchSize() : 100;
        if (request.measurements().size() > maxBatchSize) {
            throw new IllegalArgumentException("Batch size exceeds maximum allowed: " + maxBatchSize);
        }

        List<MeasurementDtos.Request> items = request.measurements();
        for (MeasurementDtos.Request item : items) {
            validateRequest(item);
        }

        presenceService.touch(deviceId);

        Instant now = Instant.now();
        List<Measurement> entities = new ArrayList<>(items.size());
        for (MeasurementDtos.Request item : items) {
            entities.add(toEntity(deviceId, item, now));
        }

        List<Measurement> savedList = measurementRepository.saveAll(entities);
        for (Measurement saved : savedList) {
            alertService.evaluateMeasurement(
                    deviceId,
                    saved.getMeasuredAt(),
                    saved.getCpuPercent(),
                    saved.getMemoryPercent()
            );
        }
        return savedList.size();
    }

    @Transactional(readOnly = true)
    public List<MeasurementDtos.HistoryItem> getHistory(
            String deviceId,
            Instant from,
            Instant to,
            Integer limit
    ) {
        if (!deviceRepository.existsById(deviceId)) {
            throw new ApiExceptions.ResourceNotFoundException("Device not found: " + deviceId);
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("'from' must not be after 'to'");
        }

        int resolvedLimit = limit == null ? DEFAULT_HISTORY_LIMIT : limit;
        if (resolvedLimit <= 0) {
            throw new IllegalArgumentException("'limit' must be greater than 0");
        }
        int maxLimit = properties.maxHistoryLimit() > 0 ? properties.maxHistoryLimit() : 500;
        int effectiveLimit = Math.min(resolvedLimit, maxLimit);
        Pageable pageable = PageRequest.of(0, effectiveLimit);

        List<Measurement> rows;
        if (from != null && to != null) {
            rows = measurementRepository.findByDeviceIdAndMeasuredAtBetweenOrderByMeasuredAtDescIdDesc(
                    deviceId, from, to, pageable
            );
        } else if (from != null) {
            rows = measurementRepository.findByDeviceIdAndMeasuredAtGreaterThanEqualOrderByMeasuredAtDescIdDesc(
                    deviceId, from, pageable
            );
        } else if (to != null) {
            rows = measurementRepository.findByDeviceIdAndMeasuredAtLessThanEqualOrderByMeasuredAtDescIdDesc(
                    deviceId, to, pageable
            );
        } else {
            rows = measurementRepository.findByDeviceIdOrderByMeasuredAtDescIdDesc(deviceId, pageable);
        }

        return rows.stream()
                .map(m -> new MeasurementDtos.HistoryItem(
                        m.getId(),
                        m.getMeasuredAt(),
                        m.getCpuPercent(),
                        m.getMemoryPercent(),
                        m.getBytesReceived(),
                        m.getBytesSent()
                ))
                .toList();
    }

    private void validateRequest(MeasurementDtos.Request request) {
        if (request == null
                || request.cpuPercent() == null
                || request.memoryPercent() == null
                || request.bytesReceived() == null
                || request.bytesSent() == null) {
            throw new IllegalArgumentException("Measurement fields must not be null");
        }
        double cpu = request.cpuPercent();
        double mem = request.memoryPercent();
        if (!Double.isFinite(cpu) || cpu < 0.0 || cpu > 100.0) {
            throw new IllegalArgumentException("cpuPercent must be finite and between 0 and 100");
        }
        if (!Double.isFinite(mem) || mem < 0.0 || mem > 100.0) {
            throw new IllegalArgumentException("memoryPercent must be finite and between 0 and 100");
        }
        if (request.bytesReceived() < 0 || request.bytesSent() < 0) {
            throw new IllegalArgumentException("Byte counters must be non-negative");
        }
    }

    private Measurement toEntity(String deviceId, MeasurementDtos.Request request, Instant fallbackTime) {
        Measurement m = new Measurement();
        m.setDeviceId(deviceId);
        m.setMeasuredAt(request.measuredAt() != null ? request.measuredAt() : fallbackTime);
        m.setCpuPercent(request.cpuPercent());
        m.setMemoryPercent(request.memoryPercent());
        m.setBytesReceived(request.bytesReceived());
        m.setBytesSent(request.bytesSent());
        return m;
    }
}
