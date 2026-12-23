package edu.netwatch.simulator;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonTest {

    @Test
    void writesAndParsesObject() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("deviceId", "NODE-001");
        body.put("name", "Device \"one\"\nline");
        body.put("cpuPercent", 93.4);
        body.put("bytesSent", 1234567890123L);
        body.put("ok", true);
        body.put("nothing", null);

        String json = Json.write(body);
        assertTrue(json.contains("\"deviceId\":\"NODE-001\""));
        assertTrue(json.contains("\\\"one\\\"\\nline"));

        Map<String, Object> parsed = Json.parseObject(json);
        assertEquals("NODE-001", Json.string(parsed, "deviceId"));
        assertEquals("Device \"one\"\nline", Json.string(parsed, "name"));
        assertEquals(93.4, parsed.get("cpuPercent"));
        assertEquals(1234567890123L, Json.longValue(parsed, "bytesSent"));
        assertEquals(Boolean.TRUE, parsed.get("ok"));
        assertTrue(parsed.containsKey("nothing"));
    }

    @Test
    void parsesCommandResponseShape() {
        Map<String, Object> parsed = Json.parseObject("{\"commandId\": 41, \"command\": \"RESTART_SIMULATION\"}");
        assertEquals(41L, Json.longValue(parsed, "commandId"));
        assertEquals("RESTART_SIMULATION", Json.string(parsed, "command"));
    }

    @Test
    void parsesNestedArraysAndNumbers() {
        Object parsed = Json.parse("{\"a\": [1, -2, 3.5, 1e2], \"b\": {\"c\": null}}");
        assertInstanceOf(Map.class, parsed);
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) parsed;
        List<?> list = (List<?>) map.get("a");
        assertEquals(List.of(1L, -2L, 3.5, 100.0), list);
        @SuppressWarnings("unchecked")
        Map<String, Object> nested = (Map<String, Object>) map.get("b");
        assertTrue(nested.containsKey("c"));
        assertEquals(null, nested.get("c"));
    }

    @Test
    void escapesControlCharacters() {
        String original = "tab\there\u0001quote\"slash\\";
        String quoted = Json.quote(original);
        assertTrue(quoted.contains("\\t"));
        assertTrue(quoted.contains("\\u0001"));
        assertEquals(original, Json.parse(quoted));
    }

    @Test
    void rejectsInvalidJson() {
        assertThrows(IllegalArgumentException.class, () -> Json.parse("{"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("{\"a\":}"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("{} trailing"));
        assertThrows(IllegalArgumentException.class, () -> Json.parseObject("[1,2]"));
        assertFalse(Json.write(List.of(1, 2)).isEmpty());
    }

    @Test
    void writeRejectsNonFiniteNumbers() {
        assertThrows(IllegalArgumentException.class, () -> Json.write(Double.NaN));
    }
}
