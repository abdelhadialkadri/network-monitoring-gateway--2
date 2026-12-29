package edu.netwatch.service;

import edu.netwatch.dto.CommandNextResponse;
import edu.netwatch.dto.CommandRequest;
import edu.netwatch.dto.CommandResponse;
import edu.netwatch.dto.CommandResultRequest;
import edu.netwatch.exception.ConflictException;
import edu.netwatch.exception.ResourceNotFoundException;
import edu.netwatch.model.CommandStatus;
import edu.netwatch.model.CommandType;
import edu.netwatch.model.Device;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.service.event.CommandDoneEvent;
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
    public CommandResponse sendCommand(String deviceId, CommandRequest request) {
        CommandType commandType = parseCommandType(request.command());
        if (!deviceRepository.existsById(deviceId)) {
            throw new ResourceNotFoundException("Device not found: " + deviceId);
        }

        Instant now = Instant.now();
        int updated = deviceRepository.enqueueCommandAtomic(
                deviceId,
                commandType,
                CommandStatus.PENDING,
                CommandStatus.DONE,
                CommandStatus.FAILED,
                now
        );

        if (updated == 0) {
            throw new ConflictException("Device already has an active command in progress: " + deviceId);
        }

        Device device = deviceRepository.findById(deviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not found: " + deviceId));

        return new CommandResponse(
                device.getCommandId(),
                device.getCommandType().name(),
                device.getCommandStatus().name()
        );
    }

    @Transactional
    public Optional<CommandNextResponse> claimNextCommand(String deviceId) {
        presenceService.touch(deviceId);
        int claimed = deviceRepository.claimNextCommandAtomic(
                deviceId,
                CommandStatus.PENDING,
                CommandStatus.SENT
        );
        if (claimed == 0) {
            return Optional.empty();
        }
        // Fresh read: the bulk update cleared the persistence context and holds the row lock.
        Device device = deviceRepository.findById(deviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not found: " + deviceId));
        return Optional.of(new CommandNextResponse(
                device.getCommandId(),
                device.getCommandType().name()
        ));
    }

    @Transactional
    public void reportResult(String deviceId, long commandId, CommandResultRequest request) {
        String wireStatus = parseResultWireStatus(request.status());
        CommandStatus targetStatus = "SUCCESS".equals(wireStatus)
                ? CommandStatus.DONE
                : CommandStatus.FAILED;

        Device device = presenceService.touch(deviceId);

        if (device.getCommandId() == null || device.getCommandId() != commandId) {
            throw new ResourceNotFoundException("Command not found for device: " + commandId);
        }

        int updated = deviceRepository.completeCommandAtomic(
                deviceId,
                commandId,
                CommandStatus.SENT,
                targetStatus
        );

        if (updated == 0) {
            throw new ConflictException("Command is not in SENT state or already completed: " + commandId);
        }

        eventPublisher.publishEvent(new CommandDoneEvent(deviceId, commandId, wireStatus));
    }

    private CommandType parseCommandType(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("Invalid command");
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if ("GET_STATUS".equals(normalized) || "RESTART_SIMULATION".equals(normalized)) {
            return CommandType.valueOf(normalized);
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