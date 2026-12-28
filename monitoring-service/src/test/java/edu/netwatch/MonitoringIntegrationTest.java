package edu.netwatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import static org.junit.jupiter.api.Assertions.assertThrows;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import static org.junit.jupiter.api.Assertions.assertTrue;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;

import edu.netwatch.dto.MonitoringDtos;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.dto.CommandDtos;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.dto.MeasurementDtos;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.dto.DeviceDtos;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.model.AlertRule;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.model.Device;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.AlertService;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.CommandService;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.DeviceService;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.HeartbeatService;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.MeasurementService;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.service.StatsService;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import java.time.Instant;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import java.time.temporal.ChronoUnit;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import java.util.List;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import org.junit.jupiter.api.Test;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import org.springframework.beans.factory.annotation.Autowired;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import org.springframework.boot.test.context.SpringBootTest;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import org.springframework.test.context.ActiveProfiles;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;
import org.springframework.transaction.annotation.Transactional;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.DeviceEnums;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class MonitoringIntegrationTest {

    @Autowired private DeviceService deviceService;
    @Autowired private MeasurementService measurementService;
    @Autowired private AlertService alertService;
    @Autowired private CommandService commandService;
    @Autowired private HeartbeatService heartbeatService;
    @Autowired private StatsService statsService;
    @Autowired private DeviceRepository deviceRepository;

    @Test
    void fullFlowAlertsCommandsAndCascadeDelete() {
        DeviceDtos.RegisterResponse reg = deviceService.register(
                new DeviceDtos.RegisterRequest("dev-1", "Edge Node 1")
        );
        assertNotNull(reg.apiKey());
        assertThrows(ApiExceptions.ConflictException.class, () ->
                deviceService.register(new DeviceDtos.RegisterRequest("dev-1", "Duplicate"))
        );

        assertEquals(1, measurementService.recordSingle(
                "dev-1", new MeasurementDtos.Request(null, 90.0, 90.0, 100L, 200L)
        ));
        assertTrue(alertService.listAlerts(true).isEmpty());

        assertEquals(1, measurementService.recordSingle(
                "dev-1", new MeasurementDtos.Request(null, 90.0, 95.0, 100L, 200L)
        ));
        List<MonitoringDtos.AlertResponse> openAlerts = alertService.listAlerts(true);
        assertEquals(1, openAlerts.size());
        assertEquals(AlertRule.MEMORY_HIGH.name(), openAlerts.get(0).rule());

        Long alertId = openAlerts.get(0).id();
        alertService.acknowledge(alertId, "operator");
        assertThrows(ApiExceptions.ConflictException.class, () -> alertService.acknowledge(alertId, "operator"));

        MeasurementDtos.BatchRequest badBatch = new MeasurementDtos.BatchRequest(List.of(
                new MeasurementDtos.Request(null, 20.0, 20.0, 10L, 10L),
                new MeasurementDtos.Request(null, 150.0, 20.0, 10L, 10L)
        ));
        assertThrows(IllegalArgumentException.class, () ->
                measurementService.recordBatch("dev-1", badBatch)
        );
        assertEquals(2L, statsService.getStats().measurements());

        var cmd = commandService.sendCommand("dev-1", new CommandDtos.CreateRequest("GET_STATUS"));
        assertEquals("PENDING", cmd.status());
        CommandDtos.NextResponse polled = commandService.claimNextCommand("dev-1").orElseThrow();
        assertEquals(cmd.commandId(), polled.commandId());
        assertTrue(commandService.claimNextCommand("dev-1").isEmpty());

        commandService.reportResult("dev-1", cmd.commandId(), new CommandDtos.ResultRequest("SUCCESS"));
        assertThrows(ApiExceptions.ConflictException.class, () ->
                commandService.reportResult("dev-1", cmd.commandId(), new CommandDtos.ResultRequest("SUCCESS"))
        );

        deviceService.deleteDevice("dev-1");
        assertThrows(ApiExceptions.ResourceNotFoundException.class, () -> deviceService.getDeviceDetail("dev-1"));
    }

    @Test
    void heartbeatMarksOnlyStaleOnlineDevicesOfflineOnce() {
        deviceService.register(new DeviceDtos.RegisterRequest("dev-stale", "Stale Node"));
        Device device = deviceRepository.findById("dev-stale").orElseThrow();
        device.setLastSeen(Instant.now().minus(2, ChronoUnit.MINUTES));
        deviceRepository.saveAndFlush(device);

        heartbeatService.checkTimeouts();
        heartbeatService.checkTimeouts();

        assertEquals(DeviceEnums.DeviceStatus.OFFLINE.name(), deviceService.getDeviceDetail("dev-stale").status());
        long offlineAlerts = alertService.listAlerts(false).stream()
                .filter(a -> "dev-stale".equals(a.deviceId()) && AlertRule.DEVICE_OFFLINE.name().equals(a.rule()))
                .count();
        assertEquals(1L, offlineAlerts);
    }
}


