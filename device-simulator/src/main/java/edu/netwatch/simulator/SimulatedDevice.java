package edu.netwatch.simulator;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

/**
 * Life cycle of one simulated device, run on its own virtual thread:
 * register once -> heartbeat -> send metrics at the configured rate -> poll for commands,
 * execute them and report the result -> disconnect explicitly on shutdown.
 */
public final class SimulatedDevice implements Runnable {

    public static final String COMMAND_GET_STATUS = "GET_STATUS";
    public static final String COMMAND_RESTART_SIMULATION = "RESTART_SIMULATION";

    public static final String RESULT_SUCCESS = "SUCCESS";
    public static final String RESULT_FAILED = "FAILED";

    static final Duration DEFAULT_HEARTBEAT_INTERVAL = Duration.ofSeconds(5);
    static final Duration DEFAULT_POLL_INTERVAL = Duration.ofSeconds(2);
    private static final long MAX_PARK_NANOS = 100_000_000L; // wake up often enough to notice shutdown quickly

    private final String deviceId;
    private final String name;
    private final int ratePerSecond;
    private final boolean silent;
    private final ApiClient api;
    private final AtomicBoolean running;
    private final long heartbeatIntervalNanos;
    private final long pollIntervalNanos;
    private final MetricsGenerator generator = new MetricsGenerator();

    private volatile String apiKey;

    public SimulatedDevice(String deviceId, String name, int ratePerSecond, boolean silent,
                           ApiClient api, AtomicBoolean running) {
        this(deviceId, name, ratePerSecond, silent, api, running,
                DEFAULT_HEARTBEAT_INTERVAL, DEFAULT_POLL_INTERVAL);
    }

    SimulatedDevice(String deviceId, String name, int ratePerSecond, boolean silent,
                    ApiClient api, AtomicBoolean running,
                    Duration heartbeatInterval, Duration pollInterval) {
        this.deviceId = deviceId;
        this.name = name;
        this.ratePerSecond = ratePerSecond;
        this.silent = silent;
        this.api = api;
        this.running = running;
        this.heartbeatIntervalNanos = heartbeatInterval.toNanos();
        this.pollIntervalNanos = pollInterval.toNanos();
    }

    @Override
    public void run() {
        String key = api.register(deviceId, name);
        if (key == null) {
            return;
        }
        this.apiKey = key;

        if (silent) {
            // Registered, then deliberately sends nothing (no heartbeat, metrics, polling or goodbye)
            // so the server's scheduled check can mark the device OFFLINE.
            while (running.get()) {
                parkQuietly(MAX_PARK_NANOS);
            }
            return;
        }

        long metricIntervalNanos = 1_000_000_000L / ratePerSecond;
        long now = System.nanoTime();
        // Jitter the first metric/poll so all devices do not fire in lockstep every interval.
        long nextMetric = now + ThreadLocalRandom.current().nextLong(metricIntervalNanos);
        long nextHeartbeat = now;
        long nextPoll = now + ThreadLocalRandom.current().nextLong(pollIntervalNanos);

        while (running.get()) {
            now = System.nanoTime();

            if (now >= nextMetric) {
                api.sendMeasurement(deviceId, key, generator.next());
                nextMetric += metricIntervalNanos;
                if (nextMetric <= now) {
                    nextMetric = now + metricIntervalNanos; // skip missed slots after a long stall
                }
            }

            now = System.nanoTime();
            if (now >= nextHeartbeat) {
                api.heartbeat(deviceId, key);
                nextHeartbeat = now + heartbeatIntervalNanos;
            }

            now = System.nanoTime();
            if (now >= nextPoll) {
                pollAndExecute(key);
                nextPoll = now + pollIntervalNanos;
            }

            long sleepNanos = Math.min(nextMetric, Math.min(nextHeartbeat, nextPoll)) - System.nanoTime();
            if (sleepNanos > 0) {
                parkQuietly(Math.min(sleepNanos, MAX_PARK_NANOS));
            }
        }
    }

    /** Sends the explicit goodbye; silent devices and devices that never registered stay quiet. */
    public void disconnect() {
        String key = apiKey;
        if (!silent && key != null) {
            api.disconnect(deviceId, key);
        }
    }

    public boolean isSilent() {
        return silent;
    }

    public boolean isRegistered() {
        return apiKey != null;
    }

    public String deviceId() {
        return deviceId;
    }

    private void pollAndExecute(String key) {
        Optional<ApiClient.Command> maybeCommand = api.pollCommand(deviceId, key);
        if (maybeCommand.isEmpty()) {
            return;
        }
        ApiClient.Command command = maybeCommand.get();
        String result = execute(command);
        api.reportResult(deviceId, key, command.commandId(), result);
    }

    private String execute(ApiClient.Command command) {
        return switch (command.command()) {
            case COMMAND_GET_STATUS -> RESULT_SUCCESS;
            case COMMAND_RESTART_SIMULATION -> {
                generator.restart();
                yield RESULT_SUCCESS;
            }
            default -> {
                System.err.println("[simulator] " + deviceId + " unknown command '" + command.command()
                        + "' for commandId=" + command.commandId());
                yield RESULT_FAILED;
            }
        };
    }

    private static void parkQuietly(long nanos) {
        if (nanos > 0 && !Thread.currentThread().isInterrupted()) {
            LockSupport.parkNanos(nanos);
        }
    }
}
