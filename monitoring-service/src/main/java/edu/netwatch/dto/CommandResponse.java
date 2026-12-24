package edu.netwatch.dto;

public record CommandResponse(long commandId, String command, String status) {}