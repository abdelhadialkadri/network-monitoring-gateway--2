package edu.netwatch.dto;

import jakarta.validation.constraints.NotBlank;

public record CommandRequest(@NotBlank String command) {}