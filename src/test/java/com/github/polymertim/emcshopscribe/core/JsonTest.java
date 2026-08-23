package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The hand-rolled JSON codec that carries the capture log (core takes no dependencies). */
class JsonTest {

	@Test
	@DisplayName("objects keep their key order and round-trip unchanged")
	void objectRoundTrip() {
		Map<String, Object> object = new LinkedHashMap<>();
		object.put("v", 1L);
		object.put("account", "FierendenMDS");
		object.put("pos", List.of(1L, -60L, 3L));
		object.put("full", false);
		object.put("server", null);

		String json = Json.write(object);
		assertEquals("{\"v\":1,\"account\":\"FierendenMDS\",\"pos\":[1,-60,3],\"full\":false,\"server\":null}", json);
		assertEquals(object, Json.parseObject(json));
	}

	@Test
	@DisplayName("whole numbers come back as longs, so positions and counts survive exactly")
	void wholeNumbersStayWhole() {
		Map<String, Object> parsed = Json.parseObject("{\"count\":64,\"deep\":-64,\"price\":1000000}");
		assertEquals(64L, parsed.get("count"));
		assertEquals(-64L, parsed.get("deep"));
		assertEquals(1000000L, parsed.get("price"));
		assertTrue(parsed.get("count") instanceof Long);
	}

	@Test
	@DisplayName("decimals are kept as doubles")
	void decimals() {
		assertEquals(1.5, Json.parseObject("{\"x\":1.5}").get("x"));
	}

	@Test
	@DisplayName("quotes, backslashes, newlines and control characters survive a round trip")
	void escaping() {
		String awkward = "line\"one\\two\nthree\tfour" + (char) 1 + "five";
		String json = Json.write(Map.of("text", awkward));

		assertEquals(awkward, Json.parseObject(json).get("text"));
		assertTrue(json.contains("\\u0001"), "control characters must be escaped: " + json);
	}

	@Test
	@DisplayName("sign text keeps non-ASCII characters as themselves (the log is UTF-8)")
	void nonAscii() {
		String text = "§aB 10K — Ünïcøde";
		assertEquals(text, Json.parseObject(Json.write(Map.of("t", text))).get("t"));
	}

	@Test
	@DisplayName("empty objects and arrays are handled")
	void empties() {
		Map<String, Object> parsed = Json.parseObject("{\"a\":{},\"b\":[],\"c\":\"\"}");
		assertEquals(Map.of(), parsed.get("a"));
		assertEquals(List.of(), parsed.get("b"));
		assertEquals("", parsed.get("c"));
	}

	@Test
	@DisplayName("whitespace between tokens is ignored")
	void whitespace() {
		assertEquals("y", Json.parseObject(" {\n  \"x\" : \"y\" ,\n  \"z\" : [ 1 , 2 ]\n} ").get("x"));
	}

	@Test
	@DisplayName("nested structures round-trip")
	void nesting() {
		String json = "{\"sign\":{\"front\":{\"runs\":[[{\"text\":\"B 10K\",\"color\":\"green\"}],[]]}}}";
		assertEquals(json, Json.write(Json.parseObject(json)));
	}

	@Test
	@DisplayName("unicode escapes are decoded")
	void unicodeEscape() {
		assertEquals("A§B", Json.parseObject("{\"t\":\"A\\u00a7B\"}").get("t"));
	}

	@Test
	@DisplayName("null is a value, not a missing key")
	void nulls() {
		Map<String, Object> parsed = Json.parseObject("{\"server\":null}");
		assertTrue(parsed.containsKey("server"));
		assertNull(parsed.get("server"));
	}

	@Test
	@DisplayName("malformed input is rejected rather than half-parsed")
	void malformed() {
		for (String bad : Arrays.asList(
				"{",                       // truncated — what a crash mid-write leaves behind
				"{\"a\":}",
				"{\"a\" 1}",
				"{\"a\":1,}",
				"{\"a\":1} trailing",
				"[1,2]",                   // an array is not a record
				"not json at all")) {
			assertThrows(IllegalArgumentException.class, () -> Json.parseObject(bad), "should reject: " + bad);
		}
	}

	@Test
	@DisplayName("values the log can't contain are refused at write time")
	void unsupportedValues() {
		assertThrows(IllegalArgumentException.class, () -> Json.write(Map.of("x", new Object())));
		assertThrows(IllegalArgumentException.class, () -> Json.write(Map.of("x", Double.NaN)));
	}
}
