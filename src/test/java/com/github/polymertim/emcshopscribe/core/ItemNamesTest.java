package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The names an export row gives a sign's item (D-52), on cases from the 2026-11-01 scan of a residence
 * selling nearly every item.
 */
class ItemNamesTest {

	private static final GameNames GAME = GameNames.of(List.of(
			"minecraft:chicken", "minecraft:cooked_chicken", "minecraft:cod", "minecraft:conduit",
			"minecraft:lime_stained_glass", "minecraft:stone_brick_slab", "minecraft:melon"), Map.of(
			"item.minecraft.chicken", "Raw Chicken",
			"item.minecraft.cooked_chicken", "Cooked Chicken",
			"item.minecraft.cod", "Raw Cod",
			"block.minecraft.conduit", "Conduit",
			"block.minecraft.lime_stained_glass", "Lime Stained Glass",
			"block.minecraft.stone_brick_slab", "Stone Brick Slab",
			"block.minecraft.melon", "Melon"));

	/** Shopkeeper's catalog as it is on these items: the aliases that fold pairs together, and EMC's own items. */
	private static final Catalog KEEPER = new Catalog(List.of(
			CatalogItem.of("Raw Chicken"),
			new CatalogItem("Cooked Chicken", List.of("Chicken")),
			new CatalogItem("Melon Slice", List.of("Melon")),
			CatalogItem.of("Melon Block"),
			CatalogItem.of("Conduit"),
			CatalogItem.of("Lime Glass"),
			new CatalogItem("Stone Brick Slab", List.of("Stonebrick Slab")),
			CatalogItem.of("Dragon Stone")));

	private static ItemNames.Names names(Catalog keeper, LearnedDictionary dictionary, String itemText) {
		return new ItemNames(GAME, keeper, dictionary).of(scanned(itemText));
	}

	private static ItemNames.Names names(Catalog keeper, String itemText) {
		return names(keeper, new LearnedDictionary(), itemText);
	}

	private static CaptureRecord scanned(String itemText) {
		return record(new ParsedSign(ParsedSign.Kind.SHOP, "Stranger", 1, Price.FREE_PRICE, null, itemText, List.of()),
				null, null);
	}

	private static CaptureRecord record(ParsedSign parse, Resolution stored, CaptureRecord.ContainerSnapshot box) {
		return new CaptureRecord(Instant.parse("2026-11-02T03:00:00Z"), box == null ? CaptureRecord.Mode.SCAN : CaptureRecord.Mode.CONTAINER,
				"Me", "minecraft:town", "utopia", null,
				new CaptureRecord.SignSnapshot(new Position(1, 64, 1), "minecraft:oak_wall_sign", null,
						List.of(parse.owner(), "1", "B FREE", parse.itemText()), null, List.of("", "", "", "")),
				parse, stored, box, false, null);
	}

	@Test
	@DisplayName("Minecraft's name comes first, so Chicken is the raw one, and Shopkeeper's is its name for that item")
	void minecraftFirst() {
		ItemNames.Names chicken = names(KEEPER, "Chicken");

		assertEquals("Raw Chicken", chicken.minecraftName());
		assertEquals("minecraft:chicken", chicken.minecraftId());
		assertEquals("Raw Chicken", chicken.shopkeeperName());
		assertEquals(Resolution.Status.EXACT, chicken.status());
	}

	@Test
	@DisplayName("Shopkeeper's reading of a sign is dropped when it is a different item the game knows")
	void noContradiction() {
		ItemNames.Names cod = names(KEEPER, "Cod");

		assertEquals("Raw Cod", cod.minecraftName());
		assertNull(cod.shopkeeperName(), "Shopkeeper's catalog reads Cod as Conduit");
	}

	@Test
	@DisplayName("an alias in Shopkeeper's catalog still decides its own column, which is what its importer would do")
	void shopkeeperColumnIsShopkeepers() {
		ItemNames.Names melon = names(KEEPER, "Melon");

		assertEquals("Melon", melon.minecraftName());
		assertEquals("Melon Slice", melon.shopkeeperName());
	}

	@Test
	@DisplayName("EMC's own items are named by Shopkeeper's catalog alone, and the game's column stays blank")
	void emcItems() {
		ItemNames.Names stone = names(KEEPER, "Dragon Stone");

		assertNull(stone.minecraftName());
		assertNull(stone.minecraftId());
		assertEquals("Dragon Stone", stone.shopkeeperName());
		assertEquals(Resolution.Status.EXACT, stone.status());
	}

	@Test
	@DisplayName("what only Shopkeeper's catalog can read, but the game knows by that name, fills the game's column too")
	void shopkeeperFillsTheGap() {
		ItemNames.Names slab = names(KEEPER, "Stonebrick Slab");

		assertEquals("Stone Brick Slab", slab.minecraftName());
		assertEquals("minecraft:stone_brick_slab", slab.minecraftId());
	}

	@Test
	@DisplayName("a dictionary name in Shopkeeper's spelling is not taken for Minecraft's")
	void dictionaryInAnotherSpelling() {
		LearnedDictionary dictionary = new LearnedDictionary();
		dictionary.teach("Lime Glass", "Lime Glass");

		assertEquals("Lime Stained Glass", names(null, dictionary, "Lime Glass").minecraftName());
		assertEquals("minecraft:lime_stained_glass", names(null, dictionary, "Lime Glass").minecraftId());
	}

	@Test
	@DisplayName("a capture the container confirmed takes its name and id from the stack")
	void containerProof() {
		ParsedSign parse = new ParsedSign(ParsedSign.Kind.SHOP, "Me", 64, Price.of(8), null, "Chicken", List.of());
		CaptureRecord.ContainerSnapshot box = new CaptureRecord.ContainerSnapshot(new Position(1, 63, 1), "minecraft:chest",
				false, List.of(new CaptureRecord.ItemStack("minecraft:cooked_chicken", "Cooked Chicken", 5)), 27, false, false, false);
		ItemNames.Names names = new ItemNames(GAME, KEEPER, new LearnedDictionary())
				.of(record(parse, Resolution.confirmed("Cooked Chicken"), box));

		assertEquals("Cooked Chicken", names.minecraftName());
		assertEquals("minecraft:cooked_chicken", names.minecraftId());
		assertEquals(Resolution.Status.CONFIRMED, names.status());
	}

	@Test
	@DisplayName("a CHOOSE sign, a sign the game cannot read and no names at all leave the columns blank")
	void blanks() {
		ParsedSign choose = new ParsedSign(ParsedSign.Kind.CHOOSE, "Stranger", 1, Price.of(500), null, "[CHOOSE]", List.of());

		assertEquals(ItemNames.Names.NONE, new ItemNames(GAME, KEEPER, null).of(record(choose, null, null)));
		assertEquals(Resolution.Status.UNRESOLVED, names(null, "Zzyzx Qwerty").status());
		assertNull(ItemNames.NONE.of(scanned("Chicken")).minecraftName());
	}

	@Test
	@DisplayName("an ambiguous sign lists what it could be")
	void ambiguous() {
		ItemNames.Names chicken = new ItemNames(GameNames.of(List.of("minecraft:chicken", "minecraft:cooked_chicken"),
				Map.of("item.minecraft.chicken", "Raw Chicken Leg", "item.minecraft.cooked_chicken", "Cooked Chicken Leg")),
				null, null).of(scanned("Chicken Leg"));

		assertEquals(Resolution.Status.AMBIGUOUS, chicken.status());
		assertEquals(List.of("Raw Chicken Leg", "Cooked Chicken Leg"), chicken.candidates());
	}
}
