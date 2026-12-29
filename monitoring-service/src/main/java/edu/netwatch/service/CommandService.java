package edu.netwatch.service;

import edu.netwatch.dto.CommandDtos;
import edu.netwatch.exception.ApiExceptions;
import edu.netwatch.model.Device;
import edu.netwatch.model.DeviceEnums;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.service.event.MonitoringEvents;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CommandService {

    private final DeviceRepository deviceRepository;
    private final DevicePresenceService presenceService;
    private final ApplicationEventPublisher eventPublisher;

    public CommandService(
            DeviceRepository deviceRepository,
            DevicePresenceService presenceService,
            ApplicationEventPublisher eventPublisher
    ) {
        this.deviceRepository = deviceRepository;
        this.presenceService = presenceService;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public CommandDtos.Response sendCommand(String deviceId, CommandDtos.CreateRequest request) {
        DeviceEnums.CommandType commandType = parseCommandType(request.command());
        if (!deviceRepository.existsById(deviceId)) {
            throw new ApiExceptions.ResourceNotFoundException("Device not found: " + deviceId);
        }

        Instant now = Instant.now();
        int updated = deviceRepository.enqueueCommandAtomic(
                deviceId,
                commandType,
                DeviceEnums.CommandStatus.PENDING,
                DeviceEnums.CommandStatus.DONE,
                DeviceEnums.CommandStatus.FAILED,
                now
        );

        if (updated == 0) {
            throw new ApiExceptions.ConflictException("Device already has an active command in progress: " + deviceId);
        }

        Device device = deviceRepository.findById(deviceId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFoundException("Device not found: " + deviceId));

        return new CommandDtos.Response(
                device.getCommandId(),
                device.getCommandType().name(),
                device.getCommandStatus().name()
        );
    }

    @Transactional
    public Optional<CommandDtos.NextResponse> claimNextCommand(String deviceId) {
        presenceService.touch(deviceId);

        int claimed = deviceRepository.claimNextCommandAtomic(
                deviceId,
                DeviceEnums.CommandStatus.PENDING,
                DeviceEnums.CommandStatus.SENT
        );
        if (claimed == 0) {
            return Optional.empty();
        }

        // Fresh read: bulk update may clear/invalidate the persistence context.
        Device device = deviceRepository.findById(deviceId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFoundException("Device not found: " + deviceId));

        return Optional.of(new CommandDtos.NextResponse(
                device.getCommandId(),
                device.getCommandType().name()
        ));
    }

    @Transactional
    public void reportResult(String deviceId, long commandId, CommandDtos.ResultRequest request) {
        String wireStatus = parseResultWireStatus(request.status());
        DeviceEnums.CommandStatus targetStatus = "SUCCESS".equals(wireStatus)
                ? DeviceEnums.CommandStatus.DONE
                : DeviceEnums.CommandStatus.FAILED;

        Device device = presenceService.touch(deviceId);

        if (device.getCommandId() == null || device.getCommandId() != commandId) {
            throw new ApiExceptions.ResourceNotFoundException("Command not found for device: " + commandId);
        }

        int updated = deviceRepository.completeCommandAtomic(
                deviceId,
                commandId,
                DeviceEnums.CommandStatus.SENT,
                targetStatus
        );

        if (updated == 0) {
            throw new ApiExceptions.ConflictException("Command is not in SENT state or already completed: " + commandId);
        }

        eventPublisher.publishEvent(new MonitoringEvents.CommandDoneEvent(deviceId, commandId, wireStatus));
    }

    private DeviceEnums.CommandType parseCommandType(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("Invalid command");
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if ("GET_STATUS".equals(normalized) || "RESTART_SIMULATION".equals(normalized)) {
            return DeviceEnums.CommandType.valueOf(normalized);
        }
        throw new IllegalArgumentException("Unsupported command: " + raw);
    }

    private String parseResultWireStatus(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("Invalid command result status");
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if ("SUCCESS".equals(normalized) || "FAILED".equals(normalized)) {
            return normalized;
        }
        throw new IllegalArgumentException("Invalid command result status: " + raw);
    }
}
