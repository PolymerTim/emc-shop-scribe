package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The per-capture chat line: the proof the owner sees while restocking. The property that
 * matters is that a correct capture reads correctly at a glance, and that the two things which
 * would make an export row wrong — a guessed item name, a link that came down to a tie — say so.
 */
class CaptureSummaryTest {

	@Test
	@DisplayName("a confirmed capture reads as item, price per lot, and stock")
	void confirmedCapture() {
		String line = CaptureSummary.line(record(
				parse(1, Price.of(10000), Price.of(1000), "Dpslt Lapis Ore"),
				Resolution.confirmed("Deepslate Lapis Lazuli Ore"),
				container(stack("Deepslate Lapis Lazuli Ore", 17)), false));

		assertTrue(line.contains("Deepslate Lapis Lazuli Ore"), line);
		assertTrue(line.contains("buy 10,000r"), line);
		assertTrue(line.contains("sell 1,000r"), line);
		assertTrue(line.contains("17 in stock"), line);
		assertFalse(line.contains("("), "nothing to warn about: " + line);
	}

	@Test
	@DisplayName("the lot size rides along with the price, the way EMC states it")
	void lotSizeIsShown() {
		String line = CaptureSummary.line(record(
				parse(64, Price.of(128), null, "Lime Gl Tcotta"),
				Resolution.confirmed("Lime Glazed Terracotta"),
				container(stack("Lime Glazed Terracotta", 64)), false));

		assertTrue(line.contains("buy 128r per 64"), line);
		assertFalse(line.contains("sell"), "a buy-only sign has no asking price to sell at: " + line);
	}

	@Test
	@DisplayName("a free shop says FREE rather than 0r")
	void freeShop() {
		String line = CaptureSummary.line(record(
				parse(1, Price.FREE_PRICE, null, "Spruce Sign"),
				Resolution.confirmed("Spruce Sign"),
				container(stack("Spruce Sign", 3)), false));

		assertTrue(line.contains("buy FREE"), line);
	}

	@Test
	@DisplayName("stock counts the item this sign sells, not the whole barrel (D-19)")
	void stockIsPerItem() {
		String line = CaptureSummary.line(record(
				parse(64, Price.of(8), null, "Stone"),
				Resolution.confirmed("Stone"),
				container(stack("Stone", 20), stack("Oak Planks", 30)), false));

		assertTrue(line.contains("20 in stock"), line);
	}

	@Test
	@DisplayName("when the resolved name is not among the contents, the total is labelled as the container's")
	void unmatchedNameFallsBackToTheTotal() {
		String line = CaptureSummary.line(record(
				parse(64, Price.of(8), null, "Lime Glass"),
				Resolution.exact("Lime Glass"),
				container(stack("Lime Stained Glass", 12)), false));

		assertTrue(line.contains("12 items in the container"), line);
		assertFalse(line.contains("in stock"), "an unmatched count must not pose as this shop's stock: " + line);
	}

	/**
	 * The other half of the case above, added with the exports: the two names are the same item seen
	 * through two vocabularies, and the catalog is what knows that. Given it, the line says stock.
	 */
	@Test
	@DisplayName("with the catalog, EMC's name and Minecraft's name are recognised as one item")
	void catalogMatchesTheContainerName() {
		String line = CaptureSummary.line(record(
				parse(64, Price.of(8), null, "Lime Glass"),
				Resolution.exact("Lime Glass"),
				container(stack("Lime Stained Glass", 12)), false),
				name -> "Lime Stained Glass".equals(name) ? "Lime Glass" : name);

		assertTrue(line.contains("12 in stock"), line);
	}

	@Test
	@DisplayName("an unidentified item name is called out")
	void unresolvedIsFlagged() {
		CaptureRecord record = record(
				parse(1, Price.of(64), null, "Splash Potion"),
				Resolution.unresolved("no catalog"),
				container(stack("Splash Potion of Healing", 4)), false);

		assertTrue(CaptureSummary.line(record).contains("item name not identified"), CaptureSummary.line(record));
		assertTrue(CaptureSummary.needsAttention(record));
	}

	@Test
	@DisplayName("an inferred name is shown, but marked as a guess")
	void inferredIsMarked() {
		String line = CaptureSummary.line(record(
				parse(1, Price.of(64), null, "Cr Deepslt Tiles"),
				Resolution.inferred("Cracked Deepslate Tiles", "word alignment"),
				container(stack("Cracked Deepslate Tiles", 9)), false));

		assertTrue(line.contains("Cracked Deepslate Tiles"), line);
		assertTrue(line.contains("inferred"), line);
	}

	@Test
	@DisplayName("a link the priority rule had to break a tie for asks to be checked (D-17)")
	void tieIsFlagged() {
		CaptureRecord record = record(
				parse(64, Price.of(64), null, "Deepslate Tiles"),
				Resolution.confirmed("Deepslate Tiles"),
				container(stack("Deepslate Tiles", 32)), true);

		assertTrue(CaptureSummary.line(record).contains("two containers qualified"), CaptureSummary.line(record));
		assertTrue(CaptureSummary.needsAttention(record));
	}

	@Test
	@DisplayName("a hopper-fed full container says the stock is a lower bound")
	void feederAndFullIsNoted() {
		CaptureRecord.ContainerSnapshot full = new CaptureRecord.ContainerSnapshot(
				new Position(0, 64, 0), "minecraft:barrel", false, List.of(stack("Cobblestone", 64)), 1, true,
				true, false);

		String line = CaptureSummary.line(record(
				parse(16, Price.of(4), null, "Cobblestone"), Resolution.confirmed("Cobblestone"), full, false));

		assertTrue(line.contains("hopper-fed and full"), line);
	}

	@Test
	@DisplayName("D-29 — a shop whose container holds none of its item says so at capture time")
	void nothingToSellIsSaidOutLoud() {
		CaptureRecord record = record(
				parse(64, Price.of(256), null, "Honey Block"),
				Resolution.exact("Honey Block"),
				container(stack("Honeycomb Block", 1728)), false);

		String line = CaptureSummary.line(record);

		assertTrue(line.contains("EMC will say out of stock"), line);
		assertTrue(CaptureSummary.needsAttention(record),
				"the owner had two of these and did not know — it must not be green");
	}

	@Test
	@DisplayName("a sold-out shop is ordinary and earns no warning")
	void emptyContainerIsNotAWarning() {
		CaptureRecord record = record(
				parse(64, Price.of(192), null, "Dark Prismarine"),
				Resolution.exact("Dark Prismarine"), container(), false);

		assertFalse(CaptureSummary.needsAttention(record),
				"warning on every empty barrel would train the owner to ignore the warning");
	}

	// ---------------------------------------------------------------- fixtures

	private static ParsedSign parse(int lotQty, Price buy, Price sell, String itemText) {
		return new ParsedSign(ParsedSign.Kind.SHOP, "FierendenMDS", lotQty, buy, sell, itemText, List.of());
	}

	private static CaptureRecord.ItemStack stack(String name, int count) {
		return new CaptureRecord.ItemStack("minecraft:" + name.toLowerCase().replace(' ', '_'), name, count);
	}

	private static CaptureRecord.ContainerSnapshot container(CaptureRecord.ItemStack... contents) {
		return new CaptureRecord.ContainerSnapshot(new Position(0, 64, 0), "minecraft:barrel", false,
				List.of(contents), 27, false, false, false);
	}

	private static CaptureRecord record(ParsedSign parse, Resolution resolve,
			CaptureRecord.ContainerSnapshot container, boolean linkAmbiguous) {
		CaptureRecord.SignSnapshot sign = new CaptureRecord.SignSnapshot(new Position(0, 65, 0),
				"minecraft:oak_wall_sign", "north",
				List.of("FierendenMDS", "1", "B 1", parse.itemText()), null, List.of("", "", "", ""));

		return new CaptureRecord(Instant.parse("2026-07-26T12:00:00Z"), CaptureRecord.Mode.CONTAINER,
				"FierendenMDS", "minecraft:overworld", "smp5", null, sign, parse, resolve, container,
				linkAmbiguous, null);
	}
}
