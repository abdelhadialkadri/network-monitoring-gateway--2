package edu.netwatch.simulator;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End-to-end test of ApiClient + SimulatedDevice against a tiny in-JDK HTTP stub of the device API. */
class SimulatorFlowTest {

    private static final String API_KEY = "test-key";

    private HttpServer server;
    private ExecutorService serverExecutor;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
        if (serverExecutor != null) {
            serverExecutor.close();
        }
    }

    @Test
    void deviceRegistersHeartbeatsSendsMetricsExecutesCommandAndDisconnects() throws Exception {
        Counters counters = Counters.create();
        String baseUrl = startServer(counters);

        RunStats stats = new RunStats();
        ApiClient api = new ApiClient(baseUrl, stats);
        AtomicBoolean running = new AtomicBoolean(true);
        SimulatedDevice device = new SimulatedDevice("NODE-001", "Test Device", 10, false, api, running,
                Duration.ofMillis(100), Duration.ofMillis(100));

        Thread thread = Thread.ofVirtual().start(device);
        try {
            assertTrue(counters.resultLatch().await(5, TimeUnit.SECONDS),
                    "device should poll, execute the command and report the result");
            // The first metric and the first poll are independently jittered within the same
            // interval, so the command can finish just before the first measurement is due.
            long metricDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (counters.measurements().get() == 0 && System.nanoTime() < metricDeadline) {
                Thread.sleep(10);
            }
        } finally {
            running.set(false);
            thread.join(3000);
        }

        assertFalse(thread.isAlive(), "device thread should stop quickly when running=false");
        device.disconnect();

        assertEquals(1, counters.registers().get());
        assertTrue(counters.heartbeats().get() > 0, "expected at least one heartbeat");
        assertTrue(counters.measurements().get() > 0, "expected at least one measurement");
        assertTrue(counters.polls().get() > 0, "expected polling");
        assertEquals(List.of("SUCCESS"), counters.results());
        assertEquals(1, counters.disconnects().get());
        assertEquals(0, stats.errors(), "all simulator requests should use expected statuses");
        assertTrue(stats.requests() >= 5);
        assertTrue(stats.summary(1000).contains("Simulator summary"));
    }

    @Test
    void silentDeviceRegistersThenSendsNothingAndSkipsGoodbye() throws Exception {
        Counters counters = Counters.create();
        String baseUrl = startServer(counters);

        RunStats stats = new RunStats();
        ApiClient api = new ApiClient(baseUrl, stats);
        AtomicBoolean running = new AtomicBoolean(true);
        SimulatedDevice device = new SimulatedDevice("NODE-001", "Silent Device", 10, true, api, running,
                Duration.ofMillis(100), Duration.ofMillis(100));

        Thread thread = Thread.ofVirtual().start(device);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (counters.registers().get() == 0 && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        Thread.sleep(300); // enough for a non-silent device to have sent traffic
        running.set(false);
        thread.join(3000);
        device.disconnect();

        assertEquals(1, counters.registers().get());
        assertEquals(0, counters.heartbeats().get());
        assertEquals(0, counters.measurements().get());
        assertEquals(0, counters.polls().get());
        assertEquals(0, counters.disconnects().get());
        assertEquals(1, stats.requests());
        assertEquals(0, stats.errors());
    }

    private String startServer(Counters counters) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverExecutor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(serverExecutor);

        server.createContext("/api/device/register", exchange -> {
            String body = readBody(exchange);
            if (!"POST".equals(exchange.getRequestMethod())) {
                respond(exchange, 405, "{}");
                return;
            }
            try {
                Map<String, Object> parsed = Json.parseObject(body);
                String deviceId = Json.string(parsed, "deviceId");
                Json.string(parsed, "name");
                counters.registers().incrementAndGet();
                respond(exchange, 201, "{\"deviceId\":" + Json.quote(deviceId) + ",\"apiKey\":\"" + API_KEY + "\"}");
            } catch (RuntimeException e) {
                respond(exchange, 400, "{}");
            }
        });

        server.createContext("/api/device/NODE-001/heartbeat", exchange -> {
            readBody(exchange);
            if (!authorized(exchange)) {
                respond(exchange, 401, "{}");
                return;
            }
            counters.heartbeats().incrementAndGet();
            respond(exchange, 204, null);
        });

        server.createContext("/api/device/NODE-001/measurements", exchange -> {
            String body = readBody(exchange);
            if (!authorized(exchange)) {
                respond(exchange, 401, "{}");
                return;
            }
            try {
                Map<String, Object> parsed = Json.parseObject(body);
                Json.string(parsed, "measuredAt");
                for (String required : List.of("cpuPercent", "memoryPercent", "bytesReceived", "bytesSent")) {
                    if (!parsed.containsKey(required)) {
                        throw new IllegalArgumentException("missing " + required);
                    }
                }
                counters.measurements().incrementAndGet();
                respond(exchange, 201, "{\"stored\":1}");
            } catch (RuntimeException e) {
                respond(exchange, 400, "{}");
            }
        });

        server.createContext("/api/device/NODE-001/commands/next", exchange -> {
            readBody(exchange);
            if (!authorized(exchange)) {
                respond(exchange, 401, "{}");
                return;
            }
            int poll = counters.polls().incrementAndGet();
            if (poll == 1) {
                respond(exchange, 200, "{\"commandId\":7,\"command\":\"RESTART_SIMULATION\"}");
            } else {
                respond(exchange, 204, null);
            }
        });

        server.createContext("/api/device/NODE-001/commands/7/result", exchange -> {
            String body = readBody(exchange);
            if (!authorized(exchange)) {
                respond(exchange, 401, "{}");
                return;
            }
            try {
                String status = Json.string(Json.parseObject(body), "status");
                counters.results().add(status);
                counters.resultLatch().countDown();
                respond(exchange, 204, null);
            } catch (RuntimeException e) {
                respond(exchange, 400, "{}");
            }
        });

        server.createContext("/api/device/NODE-001/disconnect", exchange -> {
            readBody(exchange);
            if (!authorized(exchange)) {
                respond(exchange, 401, "{}");
                return;
            }
            counters.disconnects().incrementAndGet();
            respond(exchange, 204, null);
        });

        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static boolean authorized(HttpExchange exchange) {
        return API_KEY.equals(exchange.getRequestHeaders().getFirst("X-Device-Key"));
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        try {
            if (body == null) {
                exchange.sendResponseHeaders(status, -1);
            } else {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(bytes);
                }
            }
        } finally {
            exchange.close();
        }
    }

    private record Counters(AtomicInteger registers, AtomicInteger heartbeats, AtomicInteger measurements,
                            AtomicInteger polls, List<String> results, AtomicInteger disconnects,
                            CountDownLatch resultLatch) {

        static Counters create() {
            return new Counters(new AtomicInteger(), new AtomicInteger(), new AtomicInteger(),
                    new AtomicInteger(), new CopyOnWriteArrayList<>(), new AtomicInteger(), new CountDownLatch(1));
        }
    }
}
