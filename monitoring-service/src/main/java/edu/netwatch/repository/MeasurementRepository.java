package edu.netwatch.repository;

import edu.netwatch.model.Measurement;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MeasurementRepository extends JpaRepository<Measurement, Long> {

    List<Measurement> findByDeviceIdAndMeasuredAtBetweenOrderByMeasuredAtDesc(
            String deviceId,
            Instant from,
            Instant to,
            Pageable pageable
    );

    Optional<Measurement> findTopByDeviceIdOrderByMeasuredAtDesc(String deviceId);

    void deleteByDeviceId(String deviceId);
}