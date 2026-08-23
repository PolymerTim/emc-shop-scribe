package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The rule behind the dictionary the mod ships with (D-27). The one that matters most is
 * the first: a seed built on a machine that has EMC Shopkeeper's {@code items.xml} must not carry
 * that program's item names into this repository (D-06).
 */
class SeedDictionaryTest {

	private static final Instant NOW = Instant.parse("2026-08-14T00:11:00Z");

	@Test
	@DisplayName("the seed takes the CONTAINER's name, never the record's stored resolution (D-27/D-06)")
	void neverTakesTheStoredResolution() {
		// A record captured on a machine with the catalog loaded: the resolution the mod wrote down
		// is EMC Shopkeeper's spelling ("Lime Glass"), while the container holds Minecraft's
		// ("Lime Stained Glass"). Only the latter may reach the shipped file.
		CaptureRecord record = shop("Lime Glass", "minecraft:lime_stained_glass", "Lime Stained Glass",
				Resolution.confirmed("Lime Glass"));

		SeedDictionary.Result result = SeedDictionary.build(List.of(record));

		assertEquals("Lime Stained Glass", result.entries().get("lime glass"));
		assertFalse(result.entries().containsValue("Lime Glass"), "a catalog spelling reached the seed");
	}

	@Test
	@DisplayName("only container-confirmed pairs are shipped — a guess is not knowledge")
	void onlyConfirmedPairs() {
		CaptureRecord confirmed = shop("Dpslt Lapis Ore", "minecraft:deepslate_lapis_ore",
				"Deepslate Lapis Lazuli Ore", Resolution.confirmed("Deepslate Lapis Lazuli Ore"));
		CaptureRecord empty = shop("Dark Prismarine", null, null, Resolution.exact("Dark Prismarine"));
		CaptureRecord mismatch = shop("Emerald", "minecraft:cobblestone", "Cobblestone",
				Resolution.exact("Emerald"));

		SeedDictionary.Result result = SeedDictionary.build(List.of(confirmed, empty, mismatch));

		assertEquals(1, result.entries().size());
		assertEquals("Deepslate Lapis Lazuli Ore", result.entries().get("dpslt lapis ore"));
		assertEquals(3, result.shops());
		assertEquals(2, result.withoutConfirmation(), "an empty container and a non-matching one teach nothing");
	}

	@Test
	@DisplayName("EMC's reversed word order is confirmed through the item's id (D-40)")
	void reversedWordOrderConfirmsThroughTheId() {
		// The five shops the first seeding pass had to refuse. Minecraft displays this item as
		// "Block of Gold" and EMC signs it "Gold Block" — the id's word order, which word-alignment
		// cannot reach because it matches dropped and abbreviated words, never reordered ones.
		SeedDictionary.Result result = SeedDictionary.build(List.of(
				shop("Gold Block", "minecraft:gold_block", "Block of Gold", Resolution.exact("Gold Block"))));

		assertEquals("Block of Gold", result.entries().get("gold block"));
		assertEquals(0, result.withoutConfirmation());
	}

	@Test
	@DisplayName("a sign text that confirmed as two different items is dropped, not guessed between")
	void contradictionsAreDropped() {
		CaptureRecord one = shop("Wool", "minecraft:white_wool", "White Wool", Resolution.confirmed("White Wool"));
		CaptureRecord two = shop("Wool", "minecraft:orange_wool", "Orange Wool", Resolution.confirmed("Orange Wool"));

		SeedDictionary.Result result = SeedDictionary.build(List.of(one, two));

		assertNull(result.entries().get("wool"), "a dictionary that contradicts itself is worse than a quiet one");
		assertEquals(1, result.conflicts().size());
		assertTrue(result.conflicts().get(0).contains("wool"), result.conflicts().toString());
	}

	@Test
	@DisplayName("a sign text that changed its mind twice is named once, with every item it claimed")
	void aFlipFlopIsOneConflict() {
		// A → B → A. Each change of mind used to add its own line, so the printout named the same key
		// twice and made one indecisive sign look like two problems.
		SeedDictionary.Result result = SeedDictionary.build(List.of(
				shop("Wool", "minecraft:white_wool", "White Wool", Resolution.confirmed("White Wool")),
				shop("Wool", "minecraft:orange_wool", "Orange Wool", Resolution.confirmed("Orange Wool")),
				shop("Wool", "minecraft:white_wool", "White Wool", Resolution.confirmed("White Wool"))));

		assertEquals(1, result.conflicts().size(), result.conflicts().toString());
		assertEquals("wool (White Wool / Orange Wool)", result.conflicts().get(0));
		assertNull(result.entries().get("wool"), "and the file still keeps out of it");
	}

	@Test
	@DisplayName("the file is sorted, escapes its keys, and carries no timestamp to churn the diff")
	void renderIsStable() {
		SeedDictionary.Result result = SeedDictionary.build(List.of(
				shop("White Wool", "minecraft:white_wool", "White Wool", Resolution.confirmed("White Wool")),
				shop("Dpslt Lapis Ore", "minecraft:deepslate_lapis_ore", "Deepslate Lapis Lazuli Ore",
						Resolution.confirmed("Deepslate Lapis Lazuli Ore"))));

		String text = SeedDictionary.render(result, "built by a test");

		assertTrue(text.indexOf("dpslt\\ lapis\\ ore=") < text.indexOf("white\\ wool="), "sorted:\n" + text);
		assertTrue(text.contains("dpslt\\ lapis\\ ore=Deepslate Lapis Lazuli Ore"),
				"keys need their spaces escaped or Properties reads only the first word:\n" + text);
		assertEquals(text, SeedDictionary.render(result, "built by a test"),
				"rendering twice must give the same bytes, or every regeneration looks like a change");
	}

	@Test
	@DisplayName("what the file says about itself is true: the count matches the entries")
	void headerIsHonest() {
		SeedDictionary.Result result = SeedDictionary.build(List.of(
				shop("Dpslt Lapis Ore", "minecraft:deepslate_lapis_ore", "Deepslate Lapis Lazuli Ore",
						Resolution.confirmed("Deepslate Lapis Lazuli Ore"))));

		assertTrue(SeedDictionary.render(result, "provenance here").contains("# 1 names from 1 shop signs"),
				SeedDictionary.render(result, "provenance here"));
	}

	@Test
	@DisplayName("the shipped file is real, and none of it is EMC Shopkeeper's vocabulary")
	void theShippedFileLoads() {
		LearnedDictionary shipped = new LearnedDictionary();

		// Loaded through the same path the mod uses, from the jar's own resources.
		try {
			shipped = LearnedDictionary.load(java.nio.file.Path.of("no-such-dictionary.properties"));
		} catch (java.io.IOException e) {
			throw new AssertionError(e);
		}

		assertTrue(shipped.seedSize() > 100, "the mod should ship a real dictionary, got " + shipped.seedSize());
		assertEquals(0, shipped.size(), "the seed is not the player's own learning");

		// The catalog calls this "Lime Glass"; Minecraft calls it "Lime Stained Glass". The shipped
		// file must speak Minecraft, which is the whole of D-27 in one assertion.
		assertEquals("Lime Stained Glass", shipped.lookup("Lime Glass").orElse(null));
	}

	// ---------------------------------------------------------------- fixtures

	private static CaptureRecord shop(String signText, String itemId, String itemName, Resolution stored) {
		List<CaptureRecord.ItemStack> contents = itemId == null
				? List.of()
				: List.of(new CaptureRecord.ItemStack(itemId, itemName, 64));

		return new CaptureRecord(NOW, CaptureRecord.Mode.CONTAINER, "FierendenMDS", "minecraft:town", "utopia",
				null,
				new CaptureRecord.SignSnapshot(new Position(0, 64, 0), "minecraft:oak_wall_sign", "north",
						List.of("FierendenMDS", "1", "B 1", signText), null, List.of("", "", "", "")),
				new ParsedSign(ParsedSign.Kind.SHOP, "FierendenMDS", 1, Price.of(1), null, signText, List.of()),
				stored,
				new CaptureRecord.ContainerSnapshot(new Position(0, 64, 1), "minecraft:barrel", false, contents,
						27, false, false, false),
				false, null);
	}
}
