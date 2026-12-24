package edu.netwatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.netwatch.dto.CommandRequest;
import edu.netwatch.dto.CommandResponse;
import edu.netwatch.dto.CommandResultRequest;
import edu.netwatch.dto.MeasurementRequest;
import edu.netwatch.dto.RegisterDeviceRequest;
import edu.netwatch.security.JwtService;
import edu.netwatch.service.CommandService;
import edu.netwatch.service.DeviceService;
import edu.netwatch.service.MeasurementService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:netwatch_ws_test;DB_CLOSE_DELAY=-1"
})
class WebSocketIntegrationTest {

    @LocalServerPort private int port;

    @Autowired private JwtService jwtService;
    @Autowired private DeviceService deviceService;
    @Autowired private MeasurementService measurementService;
    @Autowired private CommandService commandService;
    @Autowired private ObjectMapper objectMapper;

    @Test
    void handshakeWithMissingOrInvalidTokenIsRejectedWith401CommonJson() throws Exception {
        assertRejectedHandshake("/ws/events", "Missing or invalid token");
        assertRejectedHandshake("/ws/events?token=not-a-valid-jwt", "Missing or invalid token");
        assertRejectedHandshake("/ws/events?token=", "Missing or invalid token");
    }

    @Test
    void operatorJwtFromJwtServiceAuthorizesStatsOverRealHttpAndSetsResponseTimeHeader() throws Exception {
        String token = jwtService.issue("operator", "OPERATOR").token();
        HttpClient client = HttpClient.newHttpClient();
        java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/stats"))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        java.net.http.HttpResponse<String> response = client.send(
                request, java.net.http.HttpResponse.BodyHandlers.ofString()
        );

        assertEquals(200, response.statusCode());
        String responseTime = response.headers().firstValue("X-Response-Time").orElse(null);
        assertNotNull(responseTime, "Expected X-Response-Time header on real HTTP response");
        assertTrue(responseTime.matches("\\d+ms"), "Unexpected X-Response-Time: " + responseTime);
        assertTrue(objectMapper.readTree(response.body()).has("devices"));
    }

    @Test
    void healthIsPublicAndMetricsRequiresOperatorRole() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        java.net.http.HttpResponse<String> health = client.send(
                java.net.http.HttpRequest.newBuilder()
                        .uri(URI.create("http://127.0.0.1:" + port + "/actuator/health"))
                        .GET().build(),
                java.net.http.HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, health.statusCode());

        java.net.http.HttpResponse<String> unauthenticatedMetrics = client.send(
                java.net.http.HttpRequest.newBuilder()
                        .uri(URI.create("http://127.0.0.1:" + port + "/actuator/metrics/jvm.memory.used"))
                        .GET().build(),
                java.net.http.HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(401, unauthenticatedMetrics.statusCode());
        JsonNode error = objectMapper.readTree(unauthenticatedMetrics.body());
        assertEquals(401, error.get("status").asInt());
        assertEquals("Unauthorized", error.get("error").asText());

        String token = jwtService.issue("operator", "OPERATOR").token();
        java.net.http.HttpResponse<String> authenticatedMetrics = client.send(
                java.net.http.HttpRequest.newBuilder()
                        .uri(URI.create("http://127.0.0.1:" + port + "/actuator/metrics/jvm.memory.used"))
                        .header("Authorization", "Bearer " + token)
                        .GET().build(),
                java.net.http.HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, authenticatedMetrics.statusCode());
    }

    private void assertRejectedHandshake(String path, String expectedMessage) throws Exception {
        String rawResponse = rawHandshake(path);
        String[] parts = rawResponse.split("\r\n\r\n", 2);
        assertEquals(2, parts.length, "Expected headers and body in: " + rawResponse);

        String headers = parts[0];
        assertTrue(headers.startsWith("HTTP/1.1 401"), "Expected 401 status in: " + headers);
        assertTrue(headers.toLowerCase().contains("content-type: application/json"),
                "Expected JSON content type in: " + headers);

        JsonNode body = objectMapper.readTree(parts[1]);
        assertEquals(401, body.get("status").asInt());
        assertEquals("Unauthorized", body.get("error").asText());
        assertEquals(expectedMessage, body.get("message").asText());
        assertEquals("/ws/events", body.get("path").asText());
        assertNotNull(body.get("timestamp"));
        assertEquals(Set.of("status", "error", "message", "path", "timestamp"), fieldNames(body));
    }

    @Test
    void handshakeWithValidTokenAcceptsAndLiveEventsAreBroadcastAfterCommit() throws Exception {
        String token = jwtService.issue("operator", "OPERATOR").token();
        BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        WebSocket socket = connect(token, messages);
        String deviceId = "WS-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);

        try {
            deviceService.register(new RegisterDeviceRequest(deviceId, "WebSocket Test Node"));

            measurementService.recordSingle(deviceId, new MeasurementRequest(null, 95.0, 10.0, 10L, 20L));
            JsonNode alert = awaitMessage(messages);
            assertEquals("ALERT_RAISED", alert.get("type").asText());
            assertEquals(deviceId, alert.get("deviceId").asText());
            assertEquals("CPU_HIGH", alert.get("rule").asText());
            assertEquals(95.0, alert.get("value").asDouble(), 0.0001);
            assertEquals(Set.of("type", "deviceId", "rule", "value"), fieldNames(alert));

            CommandResponse command = commandService.sendCommand(deviceId, new CommandRequest("GET_STATUS"));
            assertNotNull(commandService.claimNextCommand(deviceId).orElseThrow());
            commandService.reportResult(
                    deviceId,
                    command.commandId(),
                    new CommandResultRequest("SUCCESS")
            );
            JsonNode commandDone = awaitMessage(messages);
            assertEquals("COMMAND_DONE", commandDone.get("type").asText());
            assertEquals(deviceId, commandDone.get("deviceId").asText());
            assertEquals(command.commandId(), commandDone.get("commandId").asLong());
            assertEquals("SUCCESS", commandDone.get("status").asText());
            assertEquals(Set.of("type", "deviceId", "commandId", "status"), fieldNames(commandDone));

            deviceService.disconnect(deviceId);
            JsonNode status = awaitMessage(messages);
            assertEquals("DEVICE_STATUS", status.get("type").asText());
            assertEquals(deviceId, status.get("deviceId").asText());
            assertEquals("ONLINE", status.get("from").asText());
            assertEquals("DISCONNECTED", status.get("to").asText());
            assertEquals(Set.of("type", "deviceId", "from", "to"), fieldNames(status));
        } finally {
            socket.abort();
        }
    }

    private WebSocket connect(String token, BlockingQueue<String> messages) throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        WebSocket.Listener listener = new WebSocket.Listener() {
            private final StringBuilder buffer = new StringBuilder();

            @Override
            public void onOpen(WebSocket webSocket) {
                webSocket.request(1);
            }

            @Override
            public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                buffer.append(data);
                if (last) {
                    messages.add(buffer.toString());
                    buffer.setLength(0);
                }
                webSocket.request(1);
                return CompletableFuture.completedFuture(null);
            }
        };
        String encoded = URLEncoder.encode(token, StandardCharsets.UTF_8);
        URI uri = URI.create("ws://127.0.0.1:" + port + "/ws/events?token=" + encoded);
        return client.newWebSocketBuilder()
                .buildAsync(uri, listener)
                .get(5, TimeUnit.SECONDS);
    }

    private JsonNode awaitMessage(BlockingQueue<String> messages) throws Exception {
        String message = messages.poll(5, TimeUnit.SECONDS);
        assertNotNull(message, "Timed out waiting for a live WebSocket event");
        return objectMapper.readTree(message);
    }

    private Set<String> fieldNames(JsonNode node) {
        Set<String> names = new java.util.HashSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private String rawHandshake(String path) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(5000);
            String request = "GET " + path + " HTTP/1.1\r\n"
                    + "Host: 127.0.0.1:" + port + "\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n"
                    + "Sec-WebSocket-Version: 13\r\n"
                    + "\r\n";
            socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();

            InputStream in = socket.getInputStream();
            ByteArrayOutputStream headerBytes = new ByteArrayOutputStream();
            int b;
            while ((b = in.read()) != -1) {
                headerBytes.write(b);
                byte[] bytes = headerBytes.toByteArray();
                int len = bytes.length;
                if (len >= 4
                        && bytes[len - 4] == '\r'
                        && bytes[len - 3] == '\n'
                        && bytes[len - 2] == '\r'
                        && bytes[len - 1] == '\n') {
                    break;
                }
            }
            String headers = headerBytes.toString(StandardCharsets.US_ASCII);
            int contentLength = 0;
            Matcher matcher = Pattern.compile("(?i)content-length:\\s*(\\d+)").matcher(headers);
            if (matcher.find()) {
                contentLength = Integer.parseInt(matcher.group(1));
            }
            byte[] body = in.readNBytes(contentLength);
            return headers + new String(body, StandardCharsets.UTF_8);
        }
    }
}
