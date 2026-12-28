package edu.netwatch.repository;

import edu.netwatch.model.Alert;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AlertRepository extends JpaRepository<Alert, Long> {

    List<Alert> findAllByOrderByRaisedAtDesc();

    List<Alert> findByAcknowledgedFalseOrderByRaisedAtDesc();

    long countByAcknowledgedFalse();

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM Alert a WHERE a.deviceId = :deviceId")
    int deleteByDeviceId(@Param("deviceId") String deviceId);
}
