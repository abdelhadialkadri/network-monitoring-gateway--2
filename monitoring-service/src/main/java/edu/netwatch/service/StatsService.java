package edu.netwatch.service;

import edu.netwatch.dto.MonitoringDtos;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.repository.AlertRepository;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.repository.MeasurementRepository;
import edu.netwatch.model.DeviceEnums;
import java.util.LinkedHashMap;
import edu.netwatch.model.DeviceEnums;
import java.util.Map;
import edu.netwatch.model.DeviceEnums;
import org.springframework.stereotype.Service;
import edu.netwatch.model.DeviceEnums;
import org.springframework.transaction.annotation.Transactional;
import edu.netwatch.model.DeviceEnums;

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
        devices.put(DeviceEnums.DeviceStatus.ONLINE.name(), deviceRepository.countByStatus(DeviceEnums.DeviceStatus.ONLINE));
        devices.put(DeviceEnums.DeviceStatus.OFFLINE.name(), deviceRepository.countByStatus(DeviceEnums.DeviceStatus.OFFLINE));
        devices.put(DeviceEnums.DeviceStatus.DISCONNECTED.name(), deviceRepository.countByStatus(DeviceEnums.DeviceStatus.DISCONNECTED));

        Map<String, Long> commands = new LinkedHashMap<>();
        commands.put(DeviceEnums.CommandStatus.PENDING.name(), deviceRepository.countByCommandStatus(DeviceEnums.CommandStatus.PENDING));
        commands.put(DeviceEnums.CommandStatus.SENT.name(), deviceRepository.countByCommandStatus(DeviceEnums.CommandStatus.SENT));
        commands.put(DeviceEnums.CommandStatus.DONE.name(), deviceRepository.countByCommandStatus(DeviceEnums.CommandStatus.DONE));
        commands.put(DeviceEnums.CommandStatus.FAILED.name(), deviceRepository.countByCommandStatus(DeviceEnums.CommandStatus.FAILED));

        long measurements = measurementRepository.count();
        long openAlerts = alertRepository.countByAcknowledgedFalse();

        return new MonitoringDtos.StatsResponse(devices, measurements, openAlerts, commands);
    }
}

