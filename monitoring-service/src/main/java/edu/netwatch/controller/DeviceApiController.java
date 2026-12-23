package edu.netwatch.controller;

import edu.netwatch.dto.MeasurementBatchRequest;
import edu.netwatch.dto.MeasurementRequest;
import edu.netwatch.dto.RegisterDeviceRequest;
import edu.netwatch.dto.RegisterDeviceResponse;
import edu.netwatch.model.Measurement;
import edu.netwatch.service.DeviceService;
import edu.netwatch.service.MeasurementService;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

    public DeviceApiController(
            DeviceService deviceService,
            MeasurementService measurementService
    ) {
        this.deviceService = deviceService;
        this.measurementService = measurementService;
    }

    public record BatchSaveResponse(String deviceId, int savedCount) {}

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
    public ResponseEntity<Measurement> recordMeasurement(
            @PathVariable("id") String id,
            @Valid @RequestBody MeasurementRequest request
    ) {
        Measurement saved = measurementService.recordSingle(id, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PostMapping("/{id}/measurements/batch")
    public ResponseEntity<BatchSaveResponse> recordBatch(
            @PathVariable("id") String id,
            @Valid @RequestBody MeasurementBatchRequest request
    ) {
        int count = measurementService.recordBatch(id, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new BatchSaveResponse(id, count));
    }

    @PostMapping("/{id}/disconnect")
    public ResponseEntity<Void> disconnect(@PathVariable("id") String id) {
        deviceService.disconnect(id);
        return ResponseEntity.noContent().build();
    }
}