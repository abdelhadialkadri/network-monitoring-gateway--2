package edu.netwatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.netwatch.dto.AlertResponse;
import edu.netwatch.dto.CommandNextResponse;
import edu.netwatch.dto.CommandRequest;
import edu.netwatch.dto.CommandResultRequest;
import edu.netwatch.dto.MeasurementBatchRequest;
import edu.netwatch.dto.MeasurementRequest;
import edu.netwatch.dto.RegisterDeviceRequest;
import edu.netwatch.dto.RegisterDeviceResponse;
import edu.netwatch.exception.ConflictException;
import edu.netwatch.exception.ResourceNotFoundException;
import edu.netwatch.model.AlertRule;
import edu.netwatch.model.Device;
import edu.netwatch.model.DeviceStatus;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.service.AlertService;
import edu.netwatch.service.CommandService;
import edu.netwatch.service.DeviceService;
import edu.netwatch.service.HeartbeatService;
import edu.netwatch.service.MeasurementService;
import edu.netwatch.service.StatsService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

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
        RegisterDeviceResponse reg = deviceService.register(
                new RegisterDeviceRequest("dev-1", "Edge Node 1")
        );
        assertNotNull(reg.apiKey());
        assertThrows(ConflictException.class, () ->
                deviceService.register(new RegisterDeviceRequest("dev-1", "Duplicate"))
        );

        assertEquals(1, measurementService.recordSingle(
                "dev-1", new MeasurementRequest(null, 90.0, 90.0, 100L, 200L)
        ));
        assertTrue(alertService.listAlerts(true).isEmpty());

        assertEquals(1, measurementService.recordSingle(
                "dev-1", new MeasurementRequest(null, 90.0, 95.0, 100L, 200L)
        ));
        List<AlertResponse> openAlerts = alertService.listAlerts(true);
        assertEquals(1, openAlerts.size());
        assertEquals(AlertRule.MEMORY_HIGH.name(), openAlerts.get(0).rule());

        Long alertId = openAlerts.get(0).id();
        alertService.acknowledge(alertId, "operator");
        assertThrows(ConflictException.class, () -> alertService.acknowledge(alertId, "operator"));

        MeasurementBatchRequest badBatch = new MeasurementBatchRequest(List.of(
                new MeasurementRequest(null, 20.0, 20.0, 10L, 10L),
                new MeasurementRequest(null, 150.0, 20.0, 10L, 10L)
        ));
        assertThrows(IllegalArgumentException.class, () ->
                measurementService.recordBatch("dev-1", badBatch)
        );
        assertEquals(2L, statsService.getStats().measurements());

        var cmd = commandService.sendCommand("dev-1", new CommandRequest("GET_STATUS"));
        assertEquals("PENDING", cmd.status());
        CommandNextResponse polled = commandService.claimNextCommand("dev-1").orElseThrow();
        assertEquals(cmd.commandId(), polled.commandId());
        assertTrue(commandService.claimNextCommand("dev-1").isEmpty());

        commandService.reportResult("dev-1", cmd.commandId(), new CommandResultRequest("SUCCESS"));
        assertThrows(ConflictException.class, () ->
                commandService.reportResult("dev-1", cmd.commandId(), new CommandResultRequest("SUCCESS"))
        );

        deviceService.deleteDevice("dev-1");
        assertThrows(ResourceNotFoundException.class, () -> deviceService.getDeviceDetail("dev-1"));
    }

    @Test
    void heartbeatMarksOnlyStaleOnlineDevicesOfflineOnce() {
        deviceService.register(new RegisterDeviceRequest("dev-stale", "Stale Node"));
        Device device = deviceRepository.findById("dev-stale").orElseThrow();
        device.setLastSeen(Instant.now().minus(2, ChronoUnit.MINUTES));
        deviceRepository.saveAndFlush(device);

        heartbeatService.checkTimeouts();
        heartbeatService.checkTimeouts();

        assertEquals(DeviceStatus.OFFLINE.name(), deviceService.getDeviceDetail("dev-stale").status());
        long offlineAlerts = alertService.listAlerts(false).stream()
                .filter(a -> "dev-stale".equals(a.deviceId()) && AlertRule.DEVICE_OFFLINE.name().equals(a.rule()))
                .count();
        assertEquals(1L, offlineAlerts);
    }
}
