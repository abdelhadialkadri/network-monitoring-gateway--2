package edu.netwatch.dto;

import jakarta.validation.constraints.NotBlank;

public record CommandResultRequest(@NotBlank String status) {}