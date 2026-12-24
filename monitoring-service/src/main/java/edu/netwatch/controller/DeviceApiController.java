package edu.netwatch.controller;

import edu.netwatch.dto.CommandNextResponse;
import edu.netwatch.dto.CommandResultRequest;
import edu.netwatch.dto.MeasurementBatchRequest;
import edu.netwatch.dto.MeasurementRequest;
import edu.netwatch.dto.MeasurementStoredResponse;
import edu.netwatch.dto.RegisterDeviceRequest;
import edu.netwatch.dto.RegisterDeviceResponse;
import edu.netwatch.service.CommandService;
import edu.netwatch.service.DeviceService;
import edu.netwatch.service.MeasurementService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/device")
public class DeviceApiController {

    private final DeviceService deviceService;
    private final MeasurementService measurementService;
    private final CommandService commandService;

    public DeviceApiController(
            DeviceService deviceService,
            MeasurementService measurementService,
            CommandService commandService
    ) {
        this.deviceService = deviceService;
        this.measurementService = measurementService;
        this.commandService = commandService;
    }

    @PostMapping("/register")
    public ResponseEntity<RegisterDeviceResponse> register(
            @Valid @RequestBody RegisterDeviceRequest request
    ) {
        RegisterDeviceResponse response = deviceService.register(request);
        URI location = URI.create("/api/devices/" + response.deviceId());
        return ResponseEntity.created(location).body(response);
    }

    @PostMapping("/{id}/heartbeat")
    public ResponseEntity<Void> heartbeat(@PathVariable("id") String id) {
        deviceService.heartbeat(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/measurements")
    public ResponseEntity<MeasurementStoredResponse> recordMeasurement(
            @PathVariable("id") String id,
            @Valid @RequestBody MeasurementRequest request
    ) {
        int stored = measurementService.recordSingle(id, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new MeasurementStoredResponse(stored));
    }

    @PostMapping("/{id}/measurements/batch")
    public ResponseEntity<MeasurementStoredResponse> recordMeasurementsBatch(
            @PathVariable("id") String id,
            @Valid @RequestBody MeasurementBatchRequest request
    ) {
        int stored = measurementService.recordBatch(id, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new MeasurementStoredResponse(stored));
    }

    @GetMapping("/{id}/commands/next")
    public ResponseEntity<CommandNextResponse> nextCommand(@PathVariable("id") String id) {
        Optional<CommandNextResponse> next = commandService.claimNextCommand(id);
        return next.map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/{id}/commands/{commandId}/result")
    public ResponseEntity<Void> reportCommandResult(
            @PathVariable("id") String id,
            @PathVariable("commandId") long commandId,
            @Valid @RequestBody CommandResultRequest request
    ) {
        commandService.reportResult(id, commandId, request);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/disconnect")
    public ResponseEntity<Void> disconnect(@PathVariable("id") String id) {
        deviceService.disconnect(id);
        return ResponseEntity.noContent().build();
    }
}