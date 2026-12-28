package edu.netwatch.repository;

import edu.netwatch.model.Measurement;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MeasurementRepository extends JpaRepository<Measurement, Long> {

    List<Measurement> findByDeviceIdOrderByMeasuredAtDescIdDesc(String deviceId, Pageable pageable);

    List<Measurement> findByDeviceIdAndMeasuredAtGreaterThanEqualOrderByMeasuredAtDescIdDesc(
            String deviceId,
            Instant from,
            Pageable pageable
    );

    List<Measurement> findByDeviceIdAndMeasuredAtLessThanEqualOrderByMeasuredAtDescIdDesc(
            String deviceId,
            Instant to,
            Pageable pageable
    );

    List<Measurement> findByDeviceIdAndMeasuredAtBetweenOrderByMeasuredAtDescIdDesc(
            String deviceId,
            Instant from,
            Instant to,
            Pageable pageable
    );

    Optional<Measurement> findTopByDeviceIdOrderByMeasuredAtDescIdDesc(String deviceId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM Measurement m WHERE m.deviceId = :deviceId")
    int deleteByDeviceId(@Param("deviceId") String deviceId);
}
