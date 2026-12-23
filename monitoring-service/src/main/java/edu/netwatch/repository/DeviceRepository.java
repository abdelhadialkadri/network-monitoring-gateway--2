package edu.netwatch.repository;

import edu.netwatch.model.CommandStatus;
import edu.netwatch.model.Device;
import edu.netwatch.model.DeviceStatus;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DeviceRepository extends JpaRepository<Device, String> {

    List<Device> findByStatus(DeviceStatus status);

    long countByStatus(DeviceStatus status);

    long countByCommandStatus(CommandStatus commandStatus);

    @Query("SELECT d FROM Device d WHERE d.status = :status AND d.lastSeen < :cutoff")
    List<Device> findTimedOutDevices(
            @Param("status") DeviceStatus status,
            @Param("cutoff") Instant cutoff
    );

    @Modifying
    @Query("""
        UPDATE Device d
           SET d.commandId = d.commandId + 1,
               d.commandType = :type,
               d.commandStatus = edu.netwatch.model.CommandStatus.PENDING,
               d.commandCreatedAt = :createdAt
         WHERE d.id = :id
           AND (d.commandStatus IS NULL OR d.commandStatus IN (
               edu.netwatch.model.CommandStatus.DONE,
               edu.netwatch.model.CommandStatus.FAILED
           ))
        """)
    int enqueueCommandAtomic(
            @Param("id") String id,
            @Param("type") edu.netwatch.model.CommandType type,
            @Param("createdAt") Instant createdAt
    );

    @Modifying
    @Query("""
        UPDATE Device d
           SET d.commandStatus = edu.netwatch.model.CommandStatus.SENT
         WHERE d.id = :id
           AND d.commandStatus = edu.netwatch.model.CommandStatus.PENDING
        """)
    int markCommandSentAtomic(@Param("id") String id);

    @Modifying
    @Query("""
        UPDATE Device d
           SET d.commandStatus = :resultStatus
         WHERE d.id = :id
           AND d.commandId = :commandId
           AND d.commandStatus = edu.netwatch.model.CommandStatus.SENT
        """)
    int reportCommandResultAtomic(
            @Param("id") String id,
            @Param("commandId") long commandId,
            @Param("resultStatus") CommandStatus resultStatus
    );
}