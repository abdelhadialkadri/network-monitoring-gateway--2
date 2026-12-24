package edu.netwatch.simulator;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Wraps the single shared {@link HttpClient} and the device-facing API calls.
 * Thread-safe: one instance is used by every simulated device's virtual thread.
 */
public final class ApiClient {

    public record Command(long commandId, String command) {
    }

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);
    private static final int MAX_LOGGED_ERRORS = 10;
    /**
     * All devices start together, but the shared HttpClient performs connection setup through one
     * selector. Letting 200 virtual threads ask for a first TLS connection at once queues ~200
     * handshakes and can exceed the 5 s request timeout before the request is even written.
     * Registrations are admitted in a small wave, and every request (measurements, heartbeats,
     * command polls, disconnects) shares a bounded number of in-flight slots so the keep-alive
     * pool warms up gradually instead of opening dozens of TLS connections at once. The limit is
     * far above the steady-state concurrency needed for 200 devices at one sample/second; it does
     * not drop requests or retry them.
     */
    private static final int REGISTRATION_CONCURRENCY = 8;
    private static final int MAX_IN_FLIGHT_REQUESTS = 24;
    private static final DateTimeFormatter ERROR_TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final HttpClient http;
    private final String baseUrl;
    private final RunStats stats;
    private final AtomicInteger loggedErrors = new AtomicInteger();
    private final Semaphore registrationPermits = new Semaphore(REGISTRATION_CONCURRENCY);
    private final Semaphore requestPermits = new Semaphore(MAX_IN_FLIGHT_REQUESTS);

    public ApiClient(String baseUrl, RunStats stats) {
        this.baseUrl = stripTrailingSlash(baseUrl);
        this.stats = stats;
        this.http = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .sslContext(trustAllSslContext())
                .build();
    }

    /**
     * LOCAL TEST ONLY. Accepts any TLS certificate so the simulator can talk to nginx with its
     * self-signed certificate. This disables certificate validation and must never be copied into
     * production code.
     */
    private static SSLContext trustAllSslContext() {
        TrustManager[] trustAll = new TrustManager[]{
                new X509TrustManager() {
                    @Override
                    public void checkClientTrusted(X509Certificate[] chain, String authType) {
                        // test-only: trust everything
                    }

                    @Override
                    public void checkServerTrusted(X509Certificate[] chain, String authType) {
                        // test-only: trust everything
                    }

                    @Override
                    public X509Certificate[] getAcceptedIssuers() {
                        return new X509Certificate[0];
                    }
                }
        };
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, trustAll, new SecureRandom());
            return context;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot initialise trust-all TLS context", e);
        }
    }

    /** Registers the device once and returns its API key, or null when registration failed. */
    public String register(String deviceId, String name) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("deviceId", deviceId);
        body.put("name", name);
        Response response;
        try {
            registrationPermits.acquire();
            try {
                response = request(HttpMethod.POST, "/api/device/register", Json.write(body), null, 201);
            } finally {
                registrationPermits.release();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            stats.record(0L, false);
            logError("POST /api/device/register interrupted while waiting to start");
            return null;
        }
        if (!response.ok()) {
            return null;
        }
        try {
            String apiKey = Json.string(Json.parseObject(response.body()), "apiKey");
            if (apiKey.isBlank()) {
                logError("register response contained an empty apiKey");
                return null;
            }
            return apiKey;
        } catch (RuntimeException e) {
            logError("register response could not be parsed: " + e.getMessage());
            return null;
        }
    }

    public boolean heartbeat(String deviceId, String apiKey) {
        return request(HttpMethod.POST, "/api/device/" + encode(deviceId) + "/heartbeat", null, apiKey, 204).ok();
    }

    public boolean sendMeasurement(String deviceId, String apiKey, MetricsGenerator.Sample sample) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("measuredAt", sample.measuredAt());
        body.put("cpuPercent", sample.cpuPercent());
        body.put("memoryPercent", sample.memoryPercent());
        body.put("bytesReceived", sample.bytesReceived());
        body.put("bytesSent", sample.bytesSent());
        Response response = request(
                HttpMethod.POST, "/api/device/" + encode(deviceId) + "/measurements", Json.write(body), apiKey, 201);
        return response.ok();
    }

    /** Polls for the next command; empty means 204 No Content, a failed request, or an unreadable body. */
    public Optional<Command> pollCommand(String deviceId, String apiKey) {
        Response response = request(
                HttpMethod.GET, "/api/device/" + encode(deviceId) + "/commands/next", null, apiKey, 200, 204);
        if (!response.ok() || response.status() == 204 || response.body().isBlank()) {
            return Optional.empty();
        }
        try {
            Map<String, Object> obj = Json.parseObject(response.body());
            long commandId = Json.longValue(obj, "commandId");
            String command = Json.string(obj, "command");
            return Optional.of(new Command(commandId, command));
        } catch (RuntimeException e) {
            logError("commands/next response could not be parsed: " + e.getMessage());
            return Optional.empty();
        }
    }

    public boolean reportResult(String deviceId, String apiKey, long commandId, String status) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status);
        Response response = request(
                HttpMethod.POST,
                "/api/device/" + encode(deviceId) + "/commands/" + commandId + "/result",
                Json.write(body),
                apiKey,
                204);
        return response.ok();
    }

    public boolean disconnect(String deviceId, String apiKey) {
        return request(HttpMethod.POST, "/api/device/" + encode(deviceId) + "/disconnect", null, apiKey, 204).ok();
    }

    private Response request(HttpMethod method, String path, String jsonBody, String apiKey, int... expectedStatuses) {
        long start = System.nanoTime();
        try {
            requestPermits.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            stats.record(System.nanoTime() - start, false);
            logError(method + " " + path + " interrupted while waiting for a request slot");
            return new Response(-1, "", false);
        }
        try {
            HttpResponse<String> response;
            try {
                HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                        .timeout(REQUEST_TIMEOUT)
                        .header("Accept", "application/json");
                if (apiKey != null) {
                    builder.header("X-Device-Key", apiKey);
                }
                if (jsonBody != null) {
                    builder.header("Content-Type", "application/json");
                    builder.method(method.name(), HttpRequest.BodyPublishers.ofString(jsonBody));
                } else {
                    builder.method(method.name(), HttpRequest.BodyPublishers.noBody());
                }
                response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                stats.record(System.nanoTime() - start, false);
                logError(method + " " + path + " interrupted");
                return new Response(-1, "", false);
            } catch (IOException | RuntimeException e) {
                stats.record(System.nanoTime() - start, false);
                logError(method + " " + path + " failed: " + e.getClass().getSimpleName()
                        + (e.getMessage() == null ? "" : ": " + e.getMessage()));
                return new Response(-1, "", false);
            }

            long latency = System.nanoTime() - start;
            boolean ok = isExpected(response.statusCode(), expectedStatuses);
            stats.record(latency, ok);
            if (!ok) {
                logError(method + " " + path + " -> HTTP " + response.statusCode() + " body=" + abbreviate(response.body()));
            }
            return new Response(response.statusCode(), response.body(), ok);
        } finally {
            requestPermits.release();
        }
    }

    private static boolean isExpected(int status, int[] expectedStatuses) {
        for (int expected : expectedStatuses) {
            if (status == expected) {
                return true;
            }
        }
        return false;
    }

    private void logError(String message) {
        if (loggedErrors.incrementAndGet() <= MAX_LOGGED_ERRORS) {
            System.err.println("[simulator] " + LocalTime.now().format(ERROR_TIME) + " " + message);
        }
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        String singleLine = text.replace('\n', ' ').replace('\r', ' ');
        return singleLine.length() <= 200 ? singleLine : singleLine.substring(0, 200) + "...";
    }

    private static String encode(String pathSegment) {
        return URLEncoder.encode(pathSegment, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String stripTrailingSlash(String url) {
        String result = url.trim();
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private enum HttpMethod {
        GET, POST
    }

    private record Response(int status, String body, boolean ok) {
    }
}
