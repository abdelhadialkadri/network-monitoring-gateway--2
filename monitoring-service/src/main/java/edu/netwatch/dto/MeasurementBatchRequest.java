package edu.netwatch.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

public record MeasurementBatchRequest(
        @NotEmpty List<@Valid MeasurementRequest> measurements
) {}