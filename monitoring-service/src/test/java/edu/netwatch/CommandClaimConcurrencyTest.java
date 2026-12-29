package edu.netwatch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import edu.netwatch.dto.CommandNextResponse;
import edu.netwatch.dto.CommandRequest;
import edu.netwatch.dto.CommandResponse;
import edu.netwatch.dto.CommandResultRequest;
import edu.netwatch.dto.RegisterDeviceRequest;
import edu.netwatch.service.CommandService;
import edu.netwatch.service.DeviceService;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class CommandClaimConcurrencyTest {

    private static final int ITERATIONS = 300;

    @Autowired private DeviceService deviceService;
    @Autowired private CommandService commandService;

    @Test
    void concurrentSendAndClaimAlwaysDeliversNewlyCreatedCommandId() throws Exception {
        String deviceId = "cmd-race-" + UUID.randomUUID().toString().substring(0, 8);
        deviceService.register(new RegisterDeviceRequest(deviceId, "Command race node"));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < ITERATIONS; i++) {
                CyclicBarrier barrier = new CyclicBarrier(2);
                Future<CommandResponse> sendFuture = executor.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return commandService.sendCommand(deviceId, new CommandRequest("GET_STATUS"));
                });
                Future<Optional<CommandNextResponse>> claimFuture = executor.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return commandService.claimNextCommand(deviceId);
                });

                CommandResponse sent = sendFuture.get(10, TimeUnit.SECONDS);
                Optional<CommandNextResponse> claimed = claimFuture.get(10, TimeUnit.SECONDS);
                final int iteration = i;
                final long sentCommandId = sent.commandId();
                CommandNextResponse delivered = claimed.orElseGet(() ->
                        commandService.claimNextCommand(deviceId)
                                .orElseThrow(() -> new AssertionError(
                                        "Command " + sentCommandId
                                                + " was not delivered on iteration " + iteration)));

                assertEquals(sentCommandId, delivered.commandId(),
                        "Iteration " + i + " delivered a stale command id");
                assertEquals("GET_STATUS", delivered.command());

                commandService.reportResult(
                        deviceId, sentCommandId, new CommandResultRequest("SUCCESS"));
            }
        } finally {
            executor.shutdownNow();
            deviceService.deleteDevice(deviceId);
        }
    }
}
