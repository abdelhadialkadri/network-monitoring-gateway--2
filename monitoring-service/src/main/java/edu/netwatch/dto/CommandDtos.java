package edu.netwatch.dto;

import java.time.Instant;

public final class CommandDtos {
    private CommandDtos() {}

    public record CreateRequest(String command) {}
    public record Response(Long commandId, String command, String status) {}
    public record DetailResponse(Long commandId, String command, String status, Instant createdAt) {}
    public record NextResponse(Long commandId, String command) {}
    public record ResultRequest(String status) {}
}