package edu.netwatch.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "device")
@DynamicUpdate
public class Device {

    @Id
    @Column(length = 64)
    private String id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "api_key_hash", nullable = false, length = 128)
    private String apiKeyHash;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 32)
    private DeviceEnums.DeviceStatus status;

    @Column(name = "registered_at", nullable = false)
    private Instant registeredAt;

    @Column(name = "last_seen")
    private Instant lastSeen;

    @Column(name = "command_id")
    private Long commandId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "command_type", length = 32)
    private DeviceEnums.CommandType commandType;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "command_status", length = 32)
    private DeviceEnums.CommandStatus commandStatus;

    @Column(name = "command_created_at")
    private Instant commandCreatedAt;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getApiKeyHash() {
        return apiKeyHash;
    }

    public void setApiKeyHash(String apiKeyHash) {
        this.apiKeyHash = apiKeyHash;
    }

    public DeviceEnums.DeviceStatus getStatus() {
        return status;
    }

    public void setStatus(DeviceEnums.DeviceStatus status) {
        this.status = status;
    }

    public Instant getRegisteredAt() {
        return registeredAt;
    }

    public void setRegisteredAt(Instant registeredAt) {
        this.registeredAt = registeredAt;
    }

    public Instant getLastSeen() {
        return lastSeen;
    }

    public void setLastSeen(Instant lastSeen) {
        this.lastSeen = lastSeen;
    }

    public Long getCommandId() {
        return commandId;
    }

    public void setCommandId(Long commandId) {
        this.commandId = commandId;
    }

    public DeviceEnums.CommandType getCommandType() {
        return commandType;
    }

    public void setCommandType(DeviceEnums.CommandType commandType) {
        this.commandType = commandType;
    }

    public DeviceEnums.CommandStatus getCommandStatus() {
        return commandStatus;
    }

    public void setCommandStatus(DeviceEnums.CommandStatus commandStatus) {
        this.commandStatus = commandStatus;
    }

    public Instant getCommandCreatedAt() {
        return commandCreatedAt;
    }

    public void setCommandCreatedAt(Instant commandCreatedAt) {
        this.commandCreatedAt = commandCreatedAt;
    }
}