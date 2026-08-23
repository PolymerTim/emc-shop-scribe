package com.github.polymertim.emcshopscribe.core;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns a {@link CaptureRecord} into one JSON line and back (schema v1 —
 * docs/specs/capture-and-export.md §4). Encoding and decoding live together on purpose: the log
 * is the source of truth, so "written records re-read identically" is the property that matters
 * and it is easiest to keep true when both halves are read side by side.
 *
 * <p>Decoding is deliberately forgiving in one direction only: <b>unknown fields are ignored</b>
 * (a newer mod version's records stay readable by an older one), but an unknown schema version or
 * a malformed value is an error rather than a silent partial record.
 */
public final class CaptureRecordCodec {

	private CaptureRecordCodec() {
	}

	// ---------------------------------------------------------------- encode

	public static String toJsonLine(CaptureRecord record) {
		return Json.write(toMap(record));
	}

	static Map<String, Object> toMap(CaptureRecord record) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("v", (long) CaptureRecord.SCHEMA_VERSION);
		map.put("ts", record.ts().toString());
		map.put("mode", record.mode().name().toLowerCase(java.util.Locale.ROOT));
		map.put("account", record.account());
		map.put("dim", record.dim());
		map.put("server", record.server());
		map.put("res", residence(record.res()));
		map.put("sign", sign(record.sign()));
		map.put("parse", parse(record.parse()));
		map.put("resolve", resolve(record.resolve()));
		map.put("container", container(record.container()));
		map.put("linkAmbiguous", record.linkAmbiguous());
		map.put("scanId", record.scanId());
		return map;
	}

	private static Object residence(CaptureRecord.Residence res) {
		if (res == null) {
			return null;
		}

		Map<String, Object> map = new LinkedHashMap<>();
		map.put("name", res.name());
		map.put("owner", res.owner());
		map.put("address", res.address() == null ? null : res.address().longValue());
		return map;
	}

	private static Object sign(CaptureRecord.SignSnapshot sign) {
		if (sign == null) {
			return null;
		}

		Map<String, Object> front = new LinkedHashMap<>();
		front.put("plain", sign.frontPlain());
		front.put("runs", runs(sign.frontRuns()));

		Map<String, Object> back = new LinkedHashMap<>();
		back.put("plain", sign.backPlain());

		Map<String, Object> map = new LinkedHashMap<>();
		map.put("pos", position(sign.pos()));
		map.put("block", sign.block());
		map.put("facing", sign.facing());
		map.put("front", front);
		map.put("back", back);
		return map;
	}

	private static Object runs(List<List<StyledRun>> lines) {
		if (lines == null) {
			return null;
		}

		List<Object> encoded = new ArrayList<>();

		for (List<StyledRun> line : lines) {
			List<Object> encodedLine = new ArrayList<>();

			for (StyledRun run : line) {
				Map<String, Object> map = new LinkedHashMap<>();
				map.put("text", run.text());
				map.put("color", run.color());
				encodedLine.add(map);
			}

			encoded.add(encodedLine);
		}

		return encoded;
	}

	private static Object parse(ParsedSign parsed) {
		if (parsed == null) {
			return null;
		}

		Map<String, Object> map = new LinkedHashMap<>();
		map.put("kind", parsed.kind().name());
		map.put("owner", parsed.owner());
		map.put("qty", parsed.lotQty() == null ? null : parsed.lotQty().longValue());
		map.put("buy", price(parsed.buy()));
		map.put("sell", price(parsed.sell()));
		map.put("itemText", parsed.itemText());
		map.put("notes", parsed.notes());
		return map;
	}

	/** Prices encode as a number, or the string "FREE", or null when the sign has no such side. */
	private static Object price(Price p) {
		if (p == null) {
			return null;
		}

		return p.free() ? "FREE" : p.amount();
	}

	private static Object resolve(Resolution resolution) {
		if (resolution == null) {
			return null;
		}

		Map<String, Object> map = new LinkedHashMap<>();
		map.put("status", resolution.status().name());
		map.put("item", resolution.item());
		map.put("candidates", resolution.candidates());
		map.put("note", resolution.note());
		return map;
	}

	private static Object container(CaptureRecord.ContainerSnapshot c) {
		if (c == null) {
			return null;
		}

		List<Object> contents = new ArrayList<>();

		for (CaptureRecord.ItemStack stack : c.contents()) {
			Map<String, Object> map = new LinkedHashMap<>();
			map.put("id", stack.id());
			map.put("name", stack.name());
			map.put("count", (long) stack.count());
			contents.add(map);
		}

		Map<String, Object> map = new LinkedHashMap<>();
		map.put("pos", position(c.pos()));
		map.put("type", c.type());
		map.put("double", c.doubleChest());
		map.put("contents", contents);
		map.put("slots", (long) c.slots());
		map.put("full", c.full());
		map.put("feeder", c.feeder());
		map.put("drain", c.drain());
		return map;
	}

	private static Object position(Position pos) {
		return pos == null ? null : List.of((long) pos.x(), (long) pos.y(), (long) pos.z());
	}

	// ---------------------------------------------------------------- decode

	public static CaptureRecord fromJsonLine(String line) {
		Map<String, Object> map = Json.parseObject(line);
		long version = required(map, "v") instanceof Number n ? n.longValue() : -1;

		if (version != CaptureRecord.SCHEMA_VERSION) {
			throw new IllegalArgumentException("capture record schema v" + version
					+ " is not readable by this build (expects v" + CaptureRecord.SCHEMA_VERSION + ")");
		}

		return new CaptureRecord(
				instant(map, "ts"),
				mode(string(map, "mode")),
				string(map, "account"),
				string(map, "dim"),
				string(map, "server"),
				readResidence(object(map, "res")),
				readSign(object(map, "sign")),
				readParse(object(map, "parse")),
				readResolve(object(map, "resolve")),
				readContainer(object(map, "container")),
				Boolean.TRUE.equals(map.get("linkAmbiguous")),
				string(map, "scanId"));
	}

	private static CaptureRecord.Mode mode(String value) {
		if (value == null) {
			throw new IllegalArgumentException("capture record has no mode");
		}

		return CaptureRecord.Mode.valueOf(value.toUpperCase(java.util.Locale.ROOT));
	}

	private static CaptureRecord.Residence readResidence(Map<String, Object> map) {
		if (map == null) {
			return null;
		}

		return new CaptureRecord.Residence(string(map, "name"), string(map, "owner"), integer(map, "address"));
	}

	private static CaptureRecord.SignSnapshot readSign(Map<String, Object> map) {
		if (map == null) {
			return null;
		}

		Map<String, Object> front = object(map, "front");
		Map<String, Object> back = object(map, "back");

		return new CaptureRecord.SignSnapshot(
				readPosition(map.get("pos")),
				string(map, "block"),
				string(map, "facing"),
				front == null ? null : strings(front.get("plain")),
				front == null ? null : readRuns(front.get("runs")),
				back == null ? null : strings(back.get("plain")));
	}

	private static List<List<StyledRun>> readRuns(Object value) {
		if (value == null) {
			return null;
		}

		List<List<StyledRun>> lines = new ArrayList<>();

		for (Object line : list(value)) {
			List<StyledRun> runs = new ArrayList<>();

			for (Object run : list(line)) {
				Map<String, Object> map = asObject(run);
				runs.add(new StyledRun(string(map, "text"), string(map, "color")));
			}

			lines.add(List.copyOf(runs));
		}

		return List.copyOf(lines);
	}

	private static ParsedSign readParse(Map<String, Object> map) {
		if (map == null) {
			return null;
		}

		List<String> notes = map.get("notes") == null ? List.of() : strings(map.get("notes"));

		return new ParsedSign(
				ParsedSign.Kind.valueOf(string(map, "kind")),
				string(map, "owner"),
				integer(map, "qty"),
				readPrice(map.get("buy")),
				readPrice(map.get("sell")),
				string(map, "itemText"),
				notes);
	}

	private static Price readPrice(Object value) {
		return switch (value) {
			case null -> null;
			case String s when s.equalsIgnoreCase("FREE") -> Price.FREE_PRICE;
			case Number n -> Price.of(n.longValue());
			default -> throw new IllegalArgumentException("not a price: " + value);
		};
	}

	private static Resolution readResolve(Map<String, Object> map) {
		if (map == null) {
			return null;
		}

		List<String> candidates = map.get("candidates") == null ? List.of() : strings(map.get("candidates"));
		return new Resolution(Resolution.Status.valueOf(string(map, "status")), string(map, "item"),
				candidates, string(map, "note"));
	}

	private static CaptureRecord.ContainerSnapshot readContainer(Map<String, Object> map) {
		if (map == null) {
			return null;
		}

		List<CaptureRecord.ItemStack> contents = new ArrayList<>();

		if (map.get("contents") != null) {
			for (Object entry : list(map.get("contents"))) {
				Map<String, Object> stack = asObject(entry);
				Integer count = integer(stack, "count");
				contents.add(new CaptureRecord.ItemStack(string(stack, "id"), string(stack, "name"),
						count == null ? 0 : count));
			}
		}

		Integer slots = integer(map, "slots");

		return new CaptureRecord.ContainerSnapshot(
				readPosition(map.get("pos")),
				string(map, "type"),
				Boolean.TRUE.equals(map.get("double")),
				List.copyOf(contents),
				slots == null ? 0 : slots,
				Boolean.TRUE.equals(map.get("full")),
				Boolean.TRUE.equals(map.get("feeder")),
				Boolean.TRUE.equals(map.get("drain")));
	}

	private static Position readPosition(Object value) {
		if (value == null) {
			return null;
		}

		List<Object> parts = list(value);

		if (parts.size() != 3) {
			throw new IllegalArgumentException("a position needs exactly 3 coordinates, got " + parts.size());
		}

		return new Position(intValue(parts.get(0)), intValue(parts.get(1)), intValue(parts.get(2)));
	}

	// ---------------------------------------------------------------- typed access helpers

	private static Object required(Map<String, Object> map, String key) {
		Object value = map.get(key);

		if (value == null) {
			throw new IllegalArgumentException("capture record is missing '" + key + "'");
		}

		return value;
	}

	private static String string(Map<String, Object> map, String key) {
		Object value = map.get(key);

		if (value == null) {
			return null;
		}

		if (!(value instanceof String s)) {
			throw new IllegalArgumentException("'" + key + "' should be a string, got " + value);
		}

		return s;
	}

	private static Integer integer(Map<String, Object> map, String key) {
		Object value = map.get(key);
		return value == null ? null : intValue(value);
	}

	private static int intValue(Object value) {
		if (!(value instanceof Number n)) {
			throw new IllegalArgumentException("expected a number, got " + value);
		}

		return Math.toIntExact(n.longValue());
	}

	private static Instant instant(Map<String, Object> map, String key) {
		String value = string(map, key);

		if (value == null) {
			throw new IllegalArgumentException("capture record is missing '" + key + "'");
		}

		try {
			return Instant.parse(value);
		} catch (DateTimeParseException e) {
			throw new IllegalArgumentException("'" + key + "' is not an ISO-8601 instant: " + value, e);
		}
	}

	private static Map<String, Object> object(Map<String, Object> map, String key) {
		Object value = map.get(key);
		return value == null ? null : asObject(value);
	}

	private static Map<String, Object> asObject(Object value) {
		if (!(value instanceof Map<?, ?> map)) {
			throw new IllegalArgumentException("expected an object, got " + value);
		}

		@SuppressWarnings("unchecked")
		Map<String, Object> typed = (Map<String, Object>) map;
		return typed;
	}

	private static List<Object> list(Object value) {
		if (!(value instanceof List<?> list)) {
			throw new IllegalArgumentException("expected an array, got " + value);
		}

		@SuppressWarnings("unchecked")
		List<Object> typed = (List<Object>) list;
		return typed;
	}

	private static List<String> strings(Object value) {
		List<String> strings = new ArrayList<>();

		for (Object entry : list(value)) {
			strings.add(entry == null ? null : String.valueOf(entry));
		}

		return java.util.Collections.unmodifiableList(strings);
	}
}
