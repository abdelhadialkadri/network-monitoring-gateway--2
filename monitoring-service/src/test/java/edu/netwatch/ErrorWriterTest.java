package edu.netwatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.netwatch.exception.ErrorWriter;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

class ErrorWriterTest {

    @Test
    void writesStandardIsoErrorPayload() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ErrorWriter writer = new ErrorWriter(mapper);
        MockHttpServletResponse response = new MockHttpServletResponse();

        writer.write(response, 401, "Missing API key", "/api/device/d1/heartbeat");

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentType().startsWith("application/json"));

        JsonNode json = mapper.readTree(response.getContentAsString());
        assertEquals(401, json.get("status").asInt());
        assertEquals("Unauthorized", json.get("error").asText());
        assertEquals("Missing API key", json.get("message").asText());
        assertEquals("/api/device/d1/heartbeat", json.get("path").asText());
        assertFalse(json.has("trace"));
        assertNotNull(Instant.parse(json.get("timestamp").asText()));
    }
}

