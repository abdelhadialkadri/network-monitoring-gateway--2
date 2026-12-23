package edu.netwatch.repository;

import edu.netwatch.model.Alert;
import edu.netwatch.model.AlertRuleType;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AlertRepository extends JpaRepository<Alert, Long> {

    List<Alert> findByAcknowledgedFalseOrderByRaisedAtDesc();

    long countByAcknowledgedFalse();

    boolean existsByDeviceIdAndRuleAndAcknowledgedFalse(String deviceId, AlertRuleType rule);

    void deleteByDeviceId(String deviceId);
}