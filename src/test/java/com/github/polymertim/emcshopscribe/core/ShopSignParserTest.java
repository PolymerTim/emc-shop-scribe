package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * The sign-grammar.md §5 test table (T01–T30) plus the edge cases the first
 * implementation pass added. Row numbers match the spec table — keep them.
 */
class ShopSignParserTest {

	private static ParsedSign parse(String l1, String l2, String l3, String l4) {
		return ShopSignParser.parse(SignInput.ofFront(l1, l2, l3, l4));
	}

	@Nested
	@DisplayName("Real signs observed on EMC 2026-07-19")
	class RealSigns {

		@Test
		@DisplayName("T01 — buy-only shop sign parses every field")
		void t01() {
			ParsedSign s = parse("FierendenMDS", "64", "B 128", "Lime Gl Tcotta");
			assertEquals(ParsedSign.Kind.SHOP, s.kind());
			assertEquals("FierendenMDS", s.owner());
			assertEquals(64, s.lotQty());
			assertTrue(s.buy() != null && !s.buy().free() && s.buy().amount() == 128, "buy should be 128");
			assertNull(s.sell(), "sell should be absent");
			assertEquals("Lime Gl Tcotta", s.itemText());
		}

		@Test
		@DisplayName("T11 — metric amount B 1K expands to 1000")
		void t11() {
			ParsedSign s = parse("FierendenMDS", "1", "B 1K", "Dpslt Lapis Ore");
			assertEquals(ParsedSign.Kind.SHOP, s.kind());
			assertEquals(1000, s.buy().amount());
		}

		@Test
		@DisplayName("T12 — ## PENDING ## is a shop mid-creation: owner and price, no item")
		void t12() {
			ParsedSign s = parse("FierendenMDS", "1", "B 1K", "## PENDING ##");
			assertEquals(ParsedSign.Kind.PENDING, s.kind());
			assertEquals("FierendenMDS", s.owner());
			assertEquals(1000, s.buy().amount());
			assertNull(s.itemText(), "PENDING signs carry no item");
		}

		@Test
		@DisplayName("T13 — dual price line B 10K : 1K S")
		void t13() {
			ParsedSign s = parse("FierendenMDS", "1", "B 10K : 1K S", "Dpslt Lapis Ore");
			assertEquals(ParsedSign.Kind.SHOP, s.kind());
			assertEquals(10000, s.buy().amount());
			assertEquals(1000, s.sell().amount());
		}

		@Test
		@DisplayName("T14 — sell-only keeps its leading colon")
		void t14() {
			ParsedSign s = parse("FierendenMDS", "1", ": 1K S", "Dpslt Lapis Ore");
			assertEquals(ParsedSign.Kind.SHOP, s.kind());
			assertNull(s.buy());
			assertEquals(1000, s.sell().amount());
		}

		@Test
		@DisplayName("T14b — sell-only without the colon parses the same")
		void t14b() {
			ParsedSign s = parse("FierendenMDS", "1", "1K S", "Dpslt Lapis Ore");
			assertEquals(ParsedSign.Kind.SHOP, s.kind());
			assertEquals(1000, s.sell().amount());
		}

		@Test
		@DisplayName("T15 — B FREE")
		void t15() {
			ParsedSign s = parse("FierendenMDS", "1", "B FREE", "Spruce Sign");
			assertEquals(ParsedSign.Kind.SHOP, s.kind());
			assertTrue(s.buy().free(), "buy should be FREE");
			assertNull(s.sell());
		}
	}

	@Nested
	@DisplayName("Synthesized rows")
	class Synthesized {

		@Test
		@DisplayName("T16 — FREE is legal on the sell side too")
		void t16() {
			ParsedSign s = parse("FierendenMDS", "64", ": FREE S", "Cobblestone");
			assertEquals(ParsedSign.Kind.SHOP, s.kind());
			assertTrue(s.sell() != null && s.sell().free(), "sell should be FREE");
		}

		@Test
		@DisplayName("T17/T18 — typed-but-unfinalized skeletons are NOT_SHOP")
		void typedSkeletonsRejected() {
			assertEquals(ParsedSign.Kind.NOT_SHOP, parse("", "1", "1000", "#").kind(), "T17 skeleton");
			assertEquals(ParsedSign.Kind.NOT_SHOP, parse("FierendenMDS", "64", "100:40", "Stone").kind(), "T18 typed price");
			assertEquals(ParsedSign.Kind.NOT_SHOP, parse("FierendenMDS", "64", "1000", "Stone").kind(), "T18b bare number");
		}

		@Test
		@DisplayName("T19/T20 — CHOOSE signs, any case, with or without a range")
		void chooseSigns() {
			assertEquals(ParsedSign.Kind.CHOOSE, parse("Alice", "64", "B 128", "choose 1-4").kind());
			assertEquals(ParsedSign.Kind.CHOOSE, parse("Alice", "64", "B 128", "choose").kind());
			assertEquals(ParsedSign.Kind.CHOOSE, parse("Alice", "64", "B 128", "Choose 4").kind());
		}

		@Test
		@DisplayName("T21 — an ordinary decorative sign is NOT_SHOP")
		void junkSign() {
			assertEquals(ParsedSign.Kind.NOT_SHOP, parse("Welcome to", "my shop!", "Great deals", "every day").kind());
		}

		@Test
		@DisplayName("T22 — decimal metric amounts parse but are flagged unverified")
		void t22() {
			ParsedSign s = parse("Alice", "64", "B 1.5K", "Stone");
			assertEquals(ParsedSign.Kind.SHOP, s.kind());
			assertEquals(1500, s.buy().amount());
			assertTrue(s.notes().stream().anyMatch(n -> n.contains("decimal")), "expected an unverified-decimal note");
		}

		@Test
		@DisplayName("T23/T24 — millions, and a tolerated legacy trailing r")
		void t23t24() {
			assertEquals(2_000_000, parse("Alice", "64", "B 2M", "Diamond Block").buy().amount());
			assertEquals(100, parse("Alice", "64", "B 100r", "Stone").buy().amount());
		}

		@Test
		@DisplayName("T25 — styling is a confidence note, never a gate")
		void t25() {
			SignInput styled = new SignInput(
					List.of("FierendenMDS", "64", "B 128", "Lime Gl Tcotta"),
					List.of(List.of(), List.of(), List.of(new StyledRun("B 128", "green")), List.of()),
					List.of("", "", "", ""));
			ParsedSign s = ShopSignParser.parse(styled);
			assertEquals(ParsedSign.Kind.SHOP, s.kind());
			assertEquals(128, s.buy().amount());
			assertTrue(s.notes().stream().anyMatch(n -> n.contains("green (buy)")), "expected a buy-styling note");
		}

		@Test
		@DisplayName("T26 — custom # text passes through as itemText for the resolver to judge")
		void t26() {
			ParsedSign s = parse("Alice", "64", "B 128", "#Best Deals Here");
			assertEquals(ParsedSign.Kind.SHOP, s.kind());
			assertEquals("#Best Deals Here", s.itemText());
		}

		@Test
		@DisplayName("T28 — junk on the back face never affects the front")
		void t28() {
			SignInput backJunk = new SignInput(
					List.of("FierendenMDS", "64", "B 128", "Deepslate"),
					null,
					List.of("mind the", "gap", "", ""));
			assertEquals(ParsedSign.Kind.SHOP, ShopSignParser.parse(backJunk).kind());
		}

		@Test
		@DisplayName("T29 — a lot quantity that is not a positive integer is NOT_SHOP")
		void t29() {
			assertEquals(ParsedSign.Kind.NOT_SHOP, parse("Alice", "sixty", "B 128", "Stone").kind());
			assertEquals(ParsedSign.Kind.NOT_SHOP, parse("Alice", "0", "B 128", "Stone").kind());
		}

		@Test
		@DisplayName("T30 — whitespace tolerated, itemText trimmed")
		void t30() {
			ParsedSign s = parse("Alice", "64", "B  128", " Stone ");
			assertEquals(ParsedSign.Kind.SHOP, s.kind());
			assertEquals(128, s.buy().amount());
			assertEquals("Stone", s.itemText());
		}
	}

	@Nested
	@DisplayName("Real signs observed on EMC 2026-07-26")
	class LaterRealSigns {

		@Test
		@DisplayName("T31 — a legacy sign with NO colour at all is still a shop")
		void t31() {
			// smp5, an old shop predating EMC's price colouring: every line renders plain black,
			// and the shop works. Colour can never become a gate (sign-grammar.md §3.4).
			SignInput uncoloured = new SignInput(
					List.of("anotherplayer2", "4", "B 28 : 16 S", "Blaze Rod"),
					List.of(List.of(new StyledRun("anotherplayer2", null)), List.of(new StyledRun("4", null)),
							List.of(new StyledRun("B 28 : 16 S", null)), List.of(new StyledRun("Blaze Rod", null))),
					List.of("", "", "", ""));
			ParsedSign s = ShopSignParser.parse(uncoloured);

			assertEquals(ParsedSign.Kind.SHOP, s.kind());
			assertEquals("anotherplayer2", s.owner());
			assertEquals(4, s.lotQty());
			assertEquals(28, s.buy().amount());
			assertEquals(16, s.sell().amount());
			assertEquals("Blaze Rod", s.itemText());
			assertTrue(s.notes().stream().anyMatch(n -> n.contains("no colour")),
					"an uncoloured price line should be noted as a legacy sign: " + s.notes());
		}

		@Test
		@DisplayName("T32 — an uncoloured sign parses identically to its coloured twin")
		void t32() {
			ParsedSign plain = ShopSignParser.parse(new SignInput(
					List.of("FierendenMDS", "64", "B 128", "Lime Glass"),
					List.of(List.of(), List.of(), List.of(new StyledRun("B 128", null)), List.of()),
					List.of("", "", "", "")));

			assertEquals(ParsedSign.Kind.SHOP, plain.kind());
			assertEquals(128, plain.buy().amount());
			assertEquals("Lime Glass", plain.itemText());
		}

		@Test
		@DisplayName("T33 — a finalized CHOOSE sign reads [CHOOSE], brackets and all")
		void t33() {
			assertEquals(ParsedSign.Kind.CHOOSE, parse("AnotherPlayer3", "1", "B 500", "[CHOOSE]").kind());
			assertEquals(ParsedSign.Kind.CHOOSE, parse("Alice", "64", "B 128", "[choose 1-4]").kind());
			assertEquals(ParsedSign.Kind.SHOP, parse("Alice", "64", "B 128", "[Chooseberry]").kind(),
					"only the CHOOSE keyword itself is special");
		}
	}

	@Nested
	@DisplayName("Edge cases beyond the table")
	class EdgeCases {

		@Test
		@DisplayName("a lowercase b marker is accepted")
		void lowercaseMarker() {
			assertEquals(ParsedSign.Kind.SHOP, parse("alice_2", "64", "b 128", "Stone").kind());
		}

		@Test
		@DisplayName("fractional rupees are not a thing — reject them")
		void fractionalRupeesRejected() {
			assertEquals(ParsedSign.Kind.NOT_SHOP, parse("Alice", "64", "B 1.5", "Stone").kind(), "bare decimal");
			assertEquals(ParsedSign.Kind.NOT_SHOP, parse("Alice", "64", "B 1.2345K", "Stone").kind(), "sub-rupee precision");
		}

		@Test
		@DisplayName("an owner line longer than a Minecraft username is NOT_SHOP")
		void overlongOwnerRejected() {
			assertEquals(ParsedSign.Kind.NOT_SHOP, parse("A_very_long_name_x", "64", "B 128", "Stone").kind());
		}
	}

	/**
	 * T34–T41 — how EMC actually renders prices, measured in game by the owner on 2026-08-11
	 * (checklist #3 D3, `sign-ground-truth.md`). The rule is not a threshold: `K` and `M` appear
	 * <b>only where abbreviating loses nothing</b>, so 1000 renders `1K` while 1001 stays 1001.
	 *
	 * <p>Two consequences the shipped parser turned out to already satisfy, which is why this is a
	 * test-only change. <b>`1000M` is a real form</b> — a billion is four digits and a suffix, not
	 * `1B` — and nothing had anticipated it. And <b>OQ3 is closed</b>: a decimal metric amount cannot
	 * occur on EMC, because EMC only abbreviates where the result is exact. T22 keeps its coverage of
	 * `1.5K` anyway; the parser accepting a form the server never sends costs nothing and the note it
	 * attaches still says the form is unverified.
	 */
	@Nested
	@DisplayName("EMC's price rendering, measured 2026-08-11")
	class PriceRendering {

		@Test
		@DisplayName("T34–T37 — abbreviated only when exact: 1K and 10K, but 1001 and 9999 in full")
		void abbreviatesOnlyWhenNothingIsLost() {
			assertEquals(1_000, parse("Alice", "64", "B 1K", "Stone").buy().amount());
			assertEquals(1_001, parse("Alice", "64", "B 1001", "Stone").buy().amount());
			assertEquals(9_999, parse("Alice", "64", "B 9999", "Stone").buy().amount());
			assertEquals(10_000, parse("Alice", "64", "B 10K", "Stone").buy().amount());
			assertEquals(10_001, parse("Alice", "64", "B 10001", "Stone").buy().amount());
		}

		@Test
		@DisplayName("T38–T40 — millions, and the unanticipated 1000M for a billion")
		void millionsAndTheBillionForm() {
			assertEquals(1_000_000, parse("Alice", "64", "B 1M", "Stone").buy().amount());
			assertEquals(1_000_000_000, parse("Alice", "64", "B 1000M", "Stone").buy().amount());
			assertEquals(1_000_000_001L, parse("Alice", "64", "B 1000000001", "Stone").buy().amount());
		}

		@Test
		@DisplayName("T41 — a dual sign at the accepted length renders both sides abbreviated")
		void dualMillions() {
			ParsedSign s = parse("Alice", "64", "B 1M : 1M S", "Stone");

			assertEquals(ParsedSign.Kind.SHOP, s.kind());
			assertEquals(1_000_000, s.buy().amount());
			assertEquals(1_000_000, s.sell().amount());
		}
	}
}
