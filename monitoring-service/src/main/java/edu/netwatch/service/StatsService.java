package edu.netwatch.service;

import edu.netwatch.dto.MonitoringDtos;
import edu.netwatch.model.CommandStatus;
import edu.netwatch.model.DeviceStatus;
import edu.netwatch.repository.AlertRepository;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.repository.MeasurementRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StatsService {

    private final DeviceRepository deviceRepository;
    private final MeasurementRepository measurementRepository;
    private final AlertRepository alertRepository;

    public StatsService(
            DeviceRepository deviceRepository,
            MeasurementRepository measurementRepository,
            AlertRepository alertRepository
    ) {
        this.deviceRepository = deviceRepository;
        this.measurementRepository = measurementRepository;
        this.alertRepository = alertRepository;
    }

    @Transactional(readOnly = true)
    public MonitoringDtos.StatsResponse getStats() {
        Map<String, Long> devices = new LinkedHashMap<>();
        devices.put(DeviceStatus.ONLINE.name(), deviceRepository.countByStatus(DeviceStatus.ONLINE));
        devices.put(DeviceStatus.OFFLINE.name(), deviceRepository.countByStatus(DeviceStatus.OFFLINE));
        devices.put(DeviceStatus.DISCONNECTED.name(), deviceRepository.countByStatus(DeviceStatus.DISCONNECTED));

        Map<String, Long> commands = new LinkedHashMap<>();
        commands.put(CommandStatus.PENDING.name(), deviceRepository.countByCommandStatus(CommandStatus.PENDING));
        commands.put(CommandStatus.SENT.name(), deviceRepository.countByCommandStatus(CommandStatus.SENT));
        commands.put(CommandStatus.DONE.name(), deviceRepository.countByCommandStatus(CommandStatus.DONE));
        commands.put(CommandStatus.FAILED.name(), deviceRepository.countByCommandStatus(CommandStatus.FAILED));

        long measurements = measurementRepository.count();
        long openAlerts = alertRepository.countByAcknowledgedFalse();

        return new MonitoringDtos.StatsResponse(devices, measurements, openAlerts, commands);
    }
}

