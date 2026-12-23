package edu.netwatch.controller;

import edu.netwatch.dto.CommandRequest;
import edu.netwatch.dto.CommandResponse;
import edu.netwatch.dto.DeviceDetailResponse;
import edu.netwatch.dto.DeviceListItemResponse;
import edu.netwatch.dto.MeasurementHistoryItem;
import edu.netwatch.service.CommandService;
import edu.netwatch.service.DeviceService;
import edu.netwatch.service.MeasurementService;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/devices")
public class DeviceController {

    private final DeviceService deviceService;
    private final MeasurementService measurementService;
    private final CommandService commandService;

    public DeviceController(
            DeviceService deviceService,
            MeasurementService measurementService,
            CommandService commandService
    ) {
        this.deviceService = deviceService;
        this.measurementService = measurementService;
        this.commandService = commandService;
    }

    @GetMapping
    public ResponseEntity<List<DeviceListItemResponse>> listDevices(
            @RequestParam(value = "status", required = false) String status
    ) {
        return ResponseEntity.ok(deviceService.listDevices(status));
    }

    @GetMapping("/{id}")
    public ResponseEntity<DeviceDetailResponse> getDevice(@PathVariable("id") String id) {
        return ResponseEntity.ok(deviceService.getDeviceDetail(id));
    }

    @GetMapping("/{id}/measurements")
    public ResponseEntity<List<MeasurementHistoryItem>> getMeasurements(
            @PathVariable("id") String id,
            @RequestParam(value = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(value = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(value = "limit", required = false) Integer limit
    ) {
        return ResponseEntity.ok(measurementService.getHistory(id, from, to, limit));
    }

    @PostMapping("/{id}/commands")
    public ResponseEntity<CommandResponse> sendCommand(
            @PathVariable("id") String id,
            @Valid @RequestBody CommandRequest request
    ) {
        CommandResponse response = commandService.sendCommand(id, request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteDevice(@PathVariable("id") String id) {
        deviceService.deleteDevice(id);
        return ResponseEntity.noContent().build();
    }
}