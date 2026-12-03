package com.jerry.code2apifox.util;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Plain unit tests for the JSON writer; no IDE fixture is needed here.
 */
class JsonTest {

    @Test
    void writesScalars() {
        assertEquals("null", Json.write(null));
        assertEquals("\"abc\"", Json.write("abc"));
        assertEquals("42", Json.write(42));
        assertEquals("true", Json.write(true));
    }

    @Test
    void escapesSpecialCharacters() {
        assertEquals("\"a\\\"b\"", Json.write("a\"b"));
        assertEquals("\"a\\\\b\"", Json.write("a\\b"));
        assertEquals("\"a\\nb\"", Json.write("a\nb"));
        assertEquals("\"\\u0001\"", Json.write("\u0001"));
    }

    @Test
    void writesNestedStructures() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("name", "demo");
        root.put("items", List.of(1, 2));
        root.put("nested", Map.of("flag", true));

        String json = Json.write(root);

        assertTrue(json.contains("\"name\": \"demo\""), json);
        assertTrue(json.contains("\"items\""), json);
        assertTrue(json.contains("\"flag\": true"), json);
        assertTrue(json.startsWith("{\n"), json);
    }

    @Test
    void writesEmptyContainers() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("obj", Map.of());
        root.put("arr", List.of());

        String json = Json.write(root);

        assertTrue(json.contains("\"obj\": {}"), json);
        assertTrue(json.contains("\"arr\": []"), json);
    }

    @Test
    @SuppressWarnings("unchecked")
    void parsesObjectsArraysAndScalars() {
        Object parsed = Json.parse("{\"success\":true,\"data\":[{\"id\":100001,\"name\":\"个人团队\"}]}");

        Map<String, Object> root = (Map<String, Object>) parsed;
        assertEquals(Boolean.TRUE, root.get("success"));
        List<Object> data = (List<Object>) root.get("data");
        assertEquals(1, data.size());
        Map<String, Object> team = (Map<String, Object>) data.get(0);
        assertEquals(100001L, team.get("id"));
        assertEquals("个人团队", team.get("name"));
    }

    @Test
    void parsesEscapesAndEmptyContainers() {
        assertEquals("a\"b", Json.parse("\"a\\\"b\""));
        assertEquals("a\nb", Json.parse("\"a\\nb\""));
        assertEquals("A", Json.parse("\"\\u0041\""));
        assertTrue(((Map<?, ?>) Json.parse("{}")).isEmpty());
        assertTrue(((List<?>) Json.parse("[]")).isEmpty());
        assertEquals(null, Json.parse("null"));
        assertEquals(1.5, Json.parse("1.5"));
    }

    @Test
    void parseRoundTripsWrittenDocument() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("name", "demo");
        root.put("flag", true);
        root.put("items", List.of(Map.of("id", 3L)));

        Object back = Json.parse(Json.write(root));

        assertEquals(root.get("name"), ((Map<?, ?>) back).get("name"));
        assertEquals(Boolean.TRUE, ((Map<?, ?>) back).get("flag"));
    }

    @Test
    void rejectsMalformedInput() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> Json.parse("{\"a\":}"));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> Json.parse(""));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> Json.parse("{} extra"));
    }
}
