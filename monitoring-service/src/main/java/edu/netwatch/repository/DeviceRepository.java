package edu.netwatch.repository;

import edu.netwatch.model.Device;
import edu.netwatch.model.DeviceEnums;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DeviceRepository extends JpaRepository<Device, String> {

    List<Device> findAllByOrderByRegisteredAtDescIdDesc();

    List<Device> findByStatusOrderByRegisteredAtDescIdDesc(DeviceEnums.DeviceStatus status);

    long countByStatus(DeviceEnums.DeviceStatus status);

    long countByCommandStatus(DeviceEnums.CommandStatus commandStatus);

    @Query("""
            SELECT d.id FROM Device d
            WHERE d.status = :status
              AND d.lastSeen IS NOT NULL
              AND d.lastSeen < :cutoff
            """)
    List<String> findTimedOutDeviceIds(
            @Param("status") DeviceEnums.DeviceStatus status,
            @Param("cutoff") Instant cutoff
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Device d
               SET d.status = :offlineStatus
             WHERE d.id = :deviceId
               AND d.status = :onlineStatus
               AND d.lastSeen IS NOT NULL
               AND d.lastSeen < :cutoff
            """)
    int markOfflineAtomic(
            @Param("deviceId") String deviceId,
            @Param("onlineStatus") DeviceEnums.DeviceStatus onlineStatus,
            @Param("offlineStatus") DeviceEnums.DeviceStatus offlineStatus,
            @Param("cutoff") Instant cutoff
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Device d
               SET d.commandId = COALESCE(d.commandId, 0) + 1,
                   d.commandType = :commandType,
                   d.commandStatus = :pendingStatus,
                   d.commandCreatedAt = :now
             WHERE d.id = :deviceId
               AND (d.commandStatus IS NULL OR d.commandStatus IN (:doneStatus, :failedStatus))
            """)
    int enqueueCommandAtomic(
            @Param("deviceId") String deviceId,
            @Param("commandType") DeviceEnums.CommandType commandType,
            @Param("pendingStatus") DeviceEnums.CommandStatus pendingStatus,
            @Param("doneStatus") DeviceEnums.CommandStatus doneStatus,
            @Param("failedStatus") DeviceEnums.CommandStatus failedStatus,
            @Param("now") Instant now
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Device d
               SET d.commandStatus = :sentStatus
             WHERE d.id = :deviceId
               AND d.commandStatus = :pendingStatus
            """)
    int claimNextCommandAtomic(
            @Param("deviceId") String deviceId,
            @Param("pendingStatus") DeviceEnums.CommandStatus pendingStatus,
            @Param("sentStatus") DeviceEnums.CommandStatus sentStatus
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Device d
               SET d.commandStatus = :resultStatus
             WHERE d.id = :deviceId
               AND d.commandId = :commandId
               AND d.commandStatus = :sentStatus
            """)
    int completeCommandAtomic(
            @Param("deviceId") String deviceId,
            @Param("commandId") long commandId,
            @Param("sentStatus") DeviceEnums.CommandStatus sentStatus,
            @Param("resultStatus") DeviceEnums.CommandStatus resultStatus
    );
}