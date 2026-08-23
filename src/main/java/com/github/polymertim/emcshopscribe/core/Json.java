package com.github.polymertim.emcshopscribe.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The smallest JSON reader/writer that covers the capture log (docs/specs/capture-and-export.md §4).
 *
 * <p>Why hand-rolled: the core tree deliberately has no dependencies beyond the JDK (ARCHITECTURE),
 * and the log is one flat record shape we control on both sides. It is not a general-purpose
 * library — it handles exactly the JSON this mod writes, and rejects anything else loudly.
 *
 * <p>Java types used on both sides: {@code Map<String,Object>} (order-preserving), {@code List<Object>},
 * {@code String}, {@code Long} or {@code Double}, {@code Boolean}, {@code null}. Whole numbers always
 * read back as {@code Long} so block positions and counts survive a round trip exactly.
 */
public final class Json {

	private Json() {
	}

	// ---------------------------------------------------------------- writing

	/** Serialises one value; no pretty-printing — capture-log lines must stay on one line. */
	public static String write(Object value) {
		StringBuilder out = new StringBuilder();
		writeValue(out, value);
		return out.toString();
	}

	private static void writeValue(StringBuilder out, Object value) {
		switch (value) {
			case null -> out.append("null");
			case String s -> writeString(out, s);
			case Boolean b -> out.append(b.booleanValue());
			case Number n -> writeNumber(out, n);
			case Map<?, ?> map -> writeObject(out, map);
			case Iterable<?> list -> writeArray(out, list);
			default -> throw new IllegalArgumentException("not a JSON value: " + value.getClass().getName());
		}
	}

	private static void writeObject(StringBuilder out, Map<?, ?> map) {
		out.append('{');
		boolean first = true;

		for (Map.Entry<?, ?> entry : map.entrySet()) {
			if (!first) {
				out.append(',');
			}

			first = false;
			writeString(out, String.valueOf(entry.getKey()));
			out.append(':');
			writeValue(out, entry.getValue());
		}

		out.append('}');
	}

	private static void writeArray(StringBuilder out, Iterable<?> values) {
		out.append('[');
		boolean first = true;

		for (Object value : values) {
			if (!first) {
				out.append(',');
			}

			first = false;
			writeValue(out, value);
		}

		out.append(']');
	}

	private static void writeNumber(StringBuilder out, Number number) {
		double d = number.doubleValue();

		if (Double.isNaN(d) || Double.isInfinite(d)) {
			throw new IllegalArgumentException("JSON has no representation for " + number);
		}

		out.append(number);
	}

	private static void writeString(StringBuilder out, String value) {
		out.append('"');

		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);

			switch (c) {
				case '"' -> out.append("\\\"");
				case '\\' -> out.append("\\\\");
				case '\n' -> out.append("\\n");
				case '\r' -> out.append("\\r");
				case '\t' -> out.append("\\t");
				case '\b' -> out.append("\\b");
				case '\f' -> out.append("\\f");
				default -> {
					// Control characters must be escaped; everything else (including §, accents,
					// emoji) is written literally — the log is UTF-8.
					if (c < 0x20) {
						out.append(String.format("\\u%04x", (int) c));
					} else {
						out.append(c);
					}
				}
			}
		}

		out.append('"');
	}

	// ---------------------------------------------------------------- reading

	/** Parses one JSON object; anything else (array, bare value, trailing junk) is an error. */
	public static Map<String, Object> parseObject(String text) {
		Object value = parse(text);

		if (!(value instanceof Map)) {
			throw new IllegalArgumentException("expected a JSON object, got "
					+ (value == null ? "null" : value.getClass().getSimpleName()));
		}

		@SuppressWarnings("unchecked")
		Map<String, Object> object = (Map<String, Object>) value;
		return object;
	}

	public static Object parse(String text) {
		Parser parser = new Parser(text);
		Object value = parser.readValue();
		parser.skipWhitespace();

		if (!parser.atEnd()) {
			throw parser.error("trailing content after the value");
		}

		return value;
	}

	private static final class Parser {
		private final String text;
		private int at;

		private Parser(String text) {
			this.text = text;
		}

		private Object readValue() {
			skipWhitespace();
			char c = peek();

			return switch (c) {
				case '{' -> readObject();
				case '[' -> readArray();
				case '"' -> readString();
				case 't' -> readKeyword("true", Boolean.TRUE);
				case 'f' -> readKeyword("false", Boolean.FALSE);
				case 'n' -> readKeyword("null", null);
				default -> readNumber();
			};
		}

		private Map<String, Object> readObject() {
			Map<String, Object> object = new LinkedHashMap<>();
			expect('{');
			skipWhitespace();

			if (peek() == '}') {
				at++;
				return object;
			}

			while (true) {
				skipWhitespace();
				String key = readString();
				skipWhitespace();
				expect(':');
				object.put(key, readValue());
				skipWhitespace();
				char c = next();

				if (c == '}') {
					return object;
				}

				if (c != ',') {
					throw error("expected ',' or '}'");
				}
			}
		}

		private List<Object> readArray() {
			List<Object> values = new ArrayList<>();
			expect('[');
			skipWhitespace();

			if (peek() == ']') {
				at++;
				return values;
			}

			while (true) {
				values.add(readValue());
				skipWhitespace();
				char c = next();

				if (c == ']') {
					return values;
				}

				if (c != ',') {
					throw error("expected ',' or ']'");
				}
			}
		}

		private String readString() {
			expect('"');
			StringBuilder value = new StringBuilder();

			while (true) {
				char c = next();

				if (c == '"') {
					return value.toString();
				}

				if (c != '\\') {
					value.append(c);
					continue;
				}

				char escape = next();

				switch (escape) {
					case '"', '\\', '/' -> value.append(escape);
					case 'n' -> value.append('\n');
					case 'r' -> value.append('\r');
					case 't' -> value.append('\t');
					case 'b' -> value.append('\b');
					case 'f' -> value.append('\f');
					case 'u' -> {
						if (at + 4 > text.length()) {
							throw error("truncated \\u escape");
						}

						value.append((char) Integer.parseInt(text.substring(at, at + 4), 16));
						at += 4;
					}
					default -> throw error("unknown escape \\" + escape);
				}
			}
		}

		private Object readNumber() {
			int start = at;

			if (peek() == '-') {
				at++;
			}

			boolean fractional = false;

			while (!atEnd()) {
				char c = text.charAt(at);

				if (c >= '0' && c <= '9') {
					at++;
				} else if (c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') {
					fractional = true;
					at++;
				} else {
					break;
				}
			}

			String literal = text.substring(start, at);

			if (literal.isEmpty() || literal.equals("-")) {
				throw error("expected a value");
			}

			try {
				return fractional ? (Object) Double.valueOf(literal) : (Object) Long.valueOf(literal);
			} catch (NumberFormatException e) {
				throw error("bad number '" + literal + "'");
			}
		}

		private Object readKeyword(String keyword, Object value) {
			if (!text.startsWith(keyword, at)) {
				throw error("expected " + keyword);
			}

			at += keyword.length();
			return value;
		}

		private void skipWhitespace() {
			while (!atEnd() && Character.isWhitespace(text.charAt(at))) {
				at++;
			}
		}

		private boolean atEnd() {
			return at >= text.length();
		}

		private char peek() {
			if (atEnd()) {
				throw error("unexpected end of input");
			}

			return text.charAt(at);
		}

		private char next() {
			char c = peek();
			at++;
			return c;
		}

		private void expect(char expected) {
			char c = next();

			if (c != expected) {
				throw error("expected '" + expected + "' but found '" + c + "'");
			}
		}

		private IllegalArgumentException error(String message) {
			return new IllegalArgumentException("JSON at offset " + at + ": " + message);
		}
	}
}
