package edu.netwatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * Shared end-to-end HTTP test covering both halves of the project:
 * Student B's device key filter and operator JWT auth, and Student A's device, measurement,
 * alert and acknowledge flow. Runs against a real random-port server, not MockMvc.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:netwatch_http_e2e;DB_CLOSE_DELAY=-1"
})
class HttpEndToEndIntegrationTest {

    @LocalServerPort private int port;

    @Autowired private ObjectMapper objectMapper;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void registerMeasureRaiseAlertAndAcknowledgeTwiceOverRealHttp() throws Exception {
        String deviceId = "HTTP-" + UUID.randomUUID().toString().substring(0, 8);

        // Operator login (public) -> JWT.
        HttpResponse<String> login = post(
                "/api/auth/login",
                "{\"username\":\"operator\",\"password\":\"operator123\"}",
                null
        );
        assertEquals(200, login.statusCode());
        JsonNode loginBody = objectMapper.readTree(login.body());
        assertEquals("OPERATOR", loginBody.get("role").asText());
        String operatorToken = loginBody.get("token").asText();

        // Device registration is public and returns 201 + Location + the one-time plain API key.
        HttpResponse<String> register = post(
                "/api/device/register",
                "{\"deviceId\":\"" + deviceId + "\",\"name\":\"HTTP E2E Node\"}",
                null
        );
        assertEquals(201, register.statusCode());
        assertEquals("/api/devices/" + deviceId,
                register.headers().firstValue("Location").orElse(null));
        JsonNode registerBody = objectMapper.readTree(register.body());
        assertEquals(deviceId, registerBody.get("deviceId").asText());
        String apiKey = registerBody.get("apiKey").asText();
        assertTrue(apiKey != null && !apiKey.isBlank());

        // Device endpoint without X-Device-Key -> 401 common JSON before the controller runs.
        HttpResponse<String> noKey = post(
                "/api/device/" + deviceId + "/measurements",
                "{\"cpuPercent\":95.0,\"memoryPercent\":20.0,\"bytesReceived\":10,\"bytesSent\":20}",
                null
        );
        assertEquals(401, noKey.statusCode());
        JsonNode noKeyBody = objectMapper.readTree(noKey.body());
        assertEquals(401, noKeyBody.get("status").asInt());
        assertEquals("Unauthorized", noKeyBody.get("error").asText());
        assertEquals("/api/device/" + deviceId + "/measurements", noKeyBody.get("path").asText());
        assertNotNull(noKeyBody.get("timestamp"));

        // Device sends a measurement with its key: CPU 95 > 90 raises CPU_HIGH.
        HttpResponse<String> measurement = post(
                "/api/device/" + deviceId + "/measurements",
                "{\"cpuPercent\":95.0,\"memoryPercent\":20.0,\"bytesReceived\":100,\"bytesSent\":200}",
                apiKey
        );
        assertEquals(201, measurement.statusCode());
        assertEquals(1, objectMapper.readTree(measurement.body()).get("stored").asInt());

        // Operator endpoints without/with JWT.
        HttpResponse<String> noToken = get("/api/alerts?open=true", null);
        assertEquals(401, noToken.statusCode());
        assertEquals(401, objectMapper.readTree(noToken.body()).get("status").asInt());

        HttpResponse<String> alertsResponse = get("/api/alerts?open=true", operatorToken);
        assertEquals(200, alertsResponse.statusCode());
        JsonNode alerts = objectMapper.readTree(alertsResponse.body());
        JsonNode alert = null;
        for (JsonNode candidate : alerts) {
            if (deviceId.equals(candidate.get("deviceId").asText())) {
                alert = candidate;
                break;
            }
        }
        assertNotNull(alert, "Expected an alert for " + deviceId);
        assertEquals("CPU_HIGH", alert.get("rule").asText());
        assertEquals(95.0, alert.get("value").asDouble(), 0.0001);
        assertFalse(alert.get("acknowledged").asBoolean());
        long alertId = alert.get("id").asLong();

        // OPERATOR cannot send commands (403 common JSON), only ADMIN can.
        HttpResponse<String> operatorCommand = post(
                "/api/devices/" + deviceId + "/commands",
                "{\"command\":\"GET_STATUS\"}",
                null,
                "Authorization", "Bearer " + operatorToken
        );
        assertEquals(403, operatorCommand.statusCode());
        JsonNode forbidden = objectMapper.readTree(operatorCommand.body());
        assertEquals(403, forbidden.get("status").asInt());
        assertEquals("Forbidden", forbidden.get("error").asText());
        assertEquals("Access denied", forbidden.get("message").asText());
        assertEquals("/api/devices/" + deviceId + "/commands", forbidden.get("path").asText());
        assertNotNull(forbidden.get("timestamp"));

        // First acknowledgement -> 200 with acknowledgedBy from the JWT subject.
        HttpResponse<String> firstAck = post(
                "/api/alerts/" + alertId + "/acknowledge",
                "",
                null,
                "Authorization", "Bearer " + operatorToken
        );
        assertEquals(200, firstAck.statusCode());
        JsonNode firstAckBody = objectMapper.readTree(firstAck.body());
        assertTrue(firstAckBody.get("acknowledged").asBoolean());
        assertEquals("operator", firstAckBody.get("acknowledgedBy").asText());
        assertFalse(firstAckBody.get("acknowledgedAt").isNull());

        // Second acknowledgement of the same alert -> 409 common JSON.
        HttpResponse<String> secondAck = post(
                "/api/alerts/" + alertId + "/acknowledge",
                "",
                null,
                "Authorization", "Bearer " + operatorToken
        );
        assertEquals(409, secondAck.statusCode());
        JsonNode conflict = objectMapper.readTree(secondAck.body());
        assertEquals(409, conflict.get("status").asInt());
        assertEquals("Conflict", conflict.get("error").asText());
        assertEquals("/api/alerts/" + alertId + "/acknowledge", conflict.get("path").asText());
        assertNotNull(conflict.get("timestamp"));
        Set<String> fields = new java.util.HashSet<>();
        conflict.fieldNames().forEachRemaining(fields::add);
        assertEquals(Set.of("status", "error", "message", "path", "timestamp"), fields);
    }

    @Test
    void invalidDeviceIdsAreRejectedAndNotStoredOverRealHttp() throws Exception {
        HttpResponse<String> login = post(
                "/api/auth/login",
                "{\"username\":\"operator\",\"password\":\"operator123\"}",
                null
        );
        assertEquals(200, login.statusCode());
        String operatorToken = objectMapper.readTree(login.body()).get("token").asText();

        for (String invalidId : new String[]{"my node", "a/b"}) {
            for (int attempt = 0; attempt < 2; attempt++) {
                HttpResponse<String> response = post(
                        "/api/device/register",
                        "{\"deviceId\":\"" + invalidId + "\",\"name\":\"Invalid Node\"}",
                        null
                );
                assertEquals(400, response.statusCode(),
                        "Expected 400 for '" + invalidId + "' on attempt " + attempt);
                JsonNode body = objectMapper.readTree(response.body());
                assertEquals(400, body.get("status").asInt());
                assertEquals("Bad Request", body.get("error").asText());
                assertEquals("/api/device/register", body.get("path").asText());
                assertNotNull(body.get("message"));
                assertNotNull(body.get("timestamp"));
            }
        }

        HttpResponse<String> devicesResponse = get("/api/devices", operatorToken);
        assertEquals(200, devicesResponse.statusCode());
        for (JsonNode device : objectMapper.readTree(devicesResponse.body())) {
            String id = device.get("id").asText();
            assertFalse("my node".equals(id));
            assertFalse("a/b".equals(id));
        }

        HttpResponse<String> valid = post(
                "/api/device/register",
                "{\"deviceId\":\"NODE-001\",\"name\":\"Valid Node\"}",
                null
        );
        assertEquals(201, valid.statusCode());
        assertEquals("/api/devices/NODE-001",
                valid.headers().firstValue("Location").orElse(null));
    }

    @Test
    void notAcceptableReturns406CommonErrorJson() throws Exception {
        HttpResponse<String> login = post(
                "/api/auth/login",
                "{\"username\":\"operator\",\"password\":\"operator123\"}",
                null
        );
        assertEquals(200, login.statusCode());
        String operatorToken = objectMapper.readTree(login.body()).get("token").asText();

        HttpResponse<String> response = getWithAccept("/api/stats", operatorToken, "application/xml");
        assertEquals(406, response.statusCode());
        assertTrue(response.headers().firstValue("Content-Type").orElse("")
                        .startsWith("application/json"),
                "Expected JSON content type, got " + response.headers().firstValue("Content-Type"));
        JsonNode body = objectMapper.readTree(response.body());
        assertEquals(406, body.get("status").asInt());
        assertEquals("Not Acceptable", body.get("error").asText());
        assertNotNull(body.get("message"));
        assertEquals("/api/stats", body.get("path").asText());
        assertNotNull(body.get("timestamp"));
        Set<String> fields = new java.util.HashSet<>();
        body.fieldNames().forEachRemaining(fields::add);
        assertEquals(Set.of("status", "error", "message", "path", "timestamp"), fields);
    }

    private HttpResponse<String> get(String path, String bearerToken) throws Exception {
        return getWithAccept(path, bearerToken, null);
    }

    private HttpResponse<String> getWithAccept(String path, String bearerToken, String accept)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .GET();
        if (bearerToken != null) {
            builder.header("Authorization", "Bearer " + bearerToken);
        }
        if (accept != null) {
            builder.header("Accept", accept);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> post(String path, String json, String deviceKey,
                                      String... headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
        if (deviceKey != null) {
            builder.header("X-Device-Key", deviceKey);
        }
        for (int i = 0; i + 1 < headers.length; i += 2) {
            builder.header(headers[i], headers[i + 1]);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
}

