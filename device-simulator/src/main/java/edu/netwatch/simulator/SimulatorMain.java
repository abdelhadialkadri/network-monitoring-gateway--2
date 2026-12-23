package edu.netwatch.simulator;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

/** Entry point of the NetWatch device simulator (plain Java, no Spring). */
public final class SimulatorMain {

    private static final String USAGE = """
            Usage:
              java -jar device-simulator-0.0.1-SNAPSHOT.jar <devices> <rate> <url> [durationSeconds] [--silent ID,ID,...]
              java -jar device-simulator-0.0.1-SNAPSHOT.jar --devices 200 --rate 1 --url https://localhost --duration 60 [--silent NODE-003]

              devices          number of simulated devices (IDs NODE-001, NODE-002, ...)
              rate             measurements per second per device
              url              base URL of the service (through nginx), e.g. https://localhost
              durationSeconds  optional; 0 or omitted means run until Ctrl+C
              --silent         comma-separated device IDs that register and then send nothing
            """;

    private SimulatorMain() {
    }

    public static void main(String[] args) {
        Options options;
        try {
            options = parseOptions(args);
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            System.err.println(USAGE);
            System.exit(2);
            return;
        }
        if (options.help()) {
            System.out.println(USAGE);
            return;
        }
        int exitCode = run(options);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static Options parseOptions(String[] args) {
        Integer devices = null;
        Integer rate = null;
        String url = null;
        Integer durationSeconds = null;
        Set<String> silent = new LinkedHashSet<>();
        List<String> positional = new ArrayList<>();

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--help".equals(arg) || "-h".equals(arg)) {
                return new Options(0, 0, "", 0, Set.of(), true);
            }
            if (arg.startsWith("--")) {
                String key;
                String value;
                int eq = arg.indexOf('=');
                if (eq > 0) {
                    key = arg.substring(0, eq);
                    value = arg.substring(eq + 1);
                } else {
                    key = arg;
                    if (i + 1 >= args.length) {
                        throw new IllegalArgumentException("Missing value for " + key);
                    }
                    value = args[++i];
                }
                switch (key) {
                    case "--devices" -> devices = parseInt(value, "--devices");
                    case "--rate" -> rate = parseInt(value, "--rate");
                    case "--url" -> url = value;
                    case "--duration" -> durationSeconds = parseInt(value, "--duration");
                    case "--silent" -> {
                        for (String id : value.split(",")) {
                            if (!id.isBlank()) {
                                silent.add(id.trim());
                            }
                        }
                    }
                    default -> throw new IllegalArgumentException("Unknown option " + key);
                }
            } else {
                positional.add(arg);
            }
        }

        if (positional.size() > 4) {
            throw new IllegalArgumentException("Too many positional arguments");
        }
        if (devices == null && positional.size() >= 1) {
            devices = parseInt(positional.get(0), "devices");
        }
        if (rate == null && positional.size() >= 2) {
            rate = parseInt(positional.get(1), "rate");
        }
        if (url == null && positional.size() >= 3) {
            url = positional.get(2);
        }
        if (durationSeconds == null && positional.size() >= 4) {
            durationSeconds = parseInt(positional.get(3), "durationSeconds");
        }

        if (devices == null || rate == null || url == null) {
            throw new IllegalArgumentException("devices, rate and url are required");
        }
        if (devices < 1 || devices > 10_000) {
            throw new IllegalArgumentException("devices must be between 1 and 10000");
        }
        if (rate < 1 || rate > 1000) {
            throw new IllegalArgumentException("rate must be between 1 and 1000 samples/s");
        }
        if (durationSeconds == null) {
            durationSeconds = 0;
        }
        if (durationSeconds < 0) {
            throw new IllegalArgumentException("duration must be >= 0 seconds");
        }
        String normalizedUrl = url.trim();
        if (!normalizedUrl.startsWith("http://") && !normalizedUrl.startsWith("https://")) {
            throw new IllegalArgumentException("url must start with http:// or https://");
        }
        try {
            URI.create(normalizedUrl);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("url is not a valid URI: " + normalizedUrl);
        }

        return new Options(devices, rate, normalizedUrl, durationSeconds, Set.copyOf(silent), false);
    }

    private static int parseInt(String text, String name) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " must be an integer, got '" + text + "'");
        }
    }

    static int run(Options options) {
        int deviceCount = options.devices();
        boolean https = options.url().startsWith("https://");
        System.out.printf(Locale.ROOT,
                "NetWatch simulator: devices=%d rate=%d/s url=%s duration=%s silent=%s%n",
                deviceCount, options.rate(), options.url(),
                options.durationSeconds() == 0 ? "until Ctrl+C" : options.durationSeconds() + "s",
                options.silentIds().isEmpty() ? "none" : options.silentIds());
        if (https) {
            System.out.println("Note: HTTPS uses a test-only trust-all SSL context (self-signed nginx certificate).");
        }

        RunStats stats = new RunStats();
        ApiClient api = new ApiClient(options.url(), stats);
        AtomicBoolean running = new AtomicBoolean(true);
        AtomicBoolean stopped = new AtomicBoolean(false);

        List<SimulatedDevice> devices = new ArrayList<>(deviceCount);
        for (int i = 1; i <= deviceCount; i++) {
            String id = String.format(Locale.ROOT, "NODE-%03d", i);
            boolean silent = options.silentIds().contains(id);
            devices.add(new SimulatedDevice(id, "Simulated " + id, options.rate(), silent, api, running));
        }

        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        long startNanos = System.nanoTime();
        for (SimulatedDevice device : devices) {
            executor.submit(device);
        }

        Runnable stopAndReport = () -> {
            if (!stopped.compareAndSet(false, true)) {
                return;
            }
            running.set(false);
            long activeMillis = Math.max(1L, (System.nanoTime() - startNanos) / 1_000_000L);

            executor.shutdown();
            try {
                if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                executor.shutdownNow();
            }

            // Explicit goodbye for every registered, non-silent device (in parallel).
            try (ExecutorService disconnectExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
                for (SimulatedDevice device : devices) {
                    disconnectExecutor.submit(device::disconnect);
                }
            }

            System.out.println();
            System.out.println(stats.summary(activeMillis));
            System.out.flush();
        };

        Thread shutdownHook = new Thread(stopAndReport, "simulator-shutdown");
        Runtime.getRuntime().addShutdownHook(shutdownHook);

        if (options.durationSeconds() > 0) {
            long deadline = System.nanoTime() + Duration.ofSeconds(options.durationSeconds()).toNanos();
            while (System.nanoTime() < deadline) {
                LockSupport.parkNanos(Math.min(deadline - System.nanoTime(), Duration.ofMillis(100).toNanos()));
            }
            stopAndReport.run();
            try {
                Runtime.getRuntime().removeShutdownHook(shutdownHook);
            } catch (IllegalStateException ignored) {
                // JVM shutdown already in progress; the hook is idempotent.
            }
        } else {
            // Run until Ctrl+C; the shutdown hook performs the graceful stop, disconnects and summary.
            while (!stopped.get()) {
                LockSupport.parkNanos(Duration.ofHours(1).toNanos());
            }
        }
        return 0;
    }

    record Options(int devices, int rate, String url, int durationSeconds, Set<String> silentIds, boolean help) {
    }
}
