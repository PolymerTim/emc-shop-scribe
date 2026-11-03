package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The game's own item names, and where they stand behind Shopkeeper's catalog (D-51). */
class GameNamesTest {

	private static final Map<String, String> ENGLISH = Map.of(
			"item.minecraft.diamond_sword", "Diamond Sword",
			"item.minecraft.golden_chestplate", "Golden Chestplate",
			"block.minecraft.iron_block", "Block of Iron",
			"block.minecraft.air", "Air",
			"item.minecraft.flower_banner_pattern", "Banner Pattern",
			"item.minecraft.creeper_banner_pattern", "Banner Pattern");

	private static final GameNames NAMES = GameNames.of(List.of(
			"minecraft:air", "minecraft:diamond_sword", "minecraft:golden_chestplate", "minecraft:iron_block",
			"minecraft:flower_banner_pattern", "minecraft:creeper_banner_pattern", "minecraft:no_such_name"), ENGLISH);

	private static final Catalog GAME = NAMES.catalog();

	private static Resolution resolve(Catalog catalog, Catalog game, String sign) {
		return new LayeredResolver(catalog, new LearnedDictionary(), game).resolve(sign, List.of());
	}

	@Test
	@DisplayName("every named item is listed once, without air or anything the language file does not name")
	void listsNamedItems() {
		assertEquals(5, GAME.size());
		assertNull(GameNames.of(List.of("minecraft:no_such_name"), ENGLISH));
	}

	@Test
	@DisplayName("items sharing a display name are each named by their id, so none is lost (D-52)")
	void sharedDisplayNames() {
		assertEquals("minecraft:creeper_banner_pattern", NAMES.idOf("Creeper Banner Pattern"));
		assertEquals("Flower Banner Pattern", NAMES.nameOf("minecraft:flower_banner_pattern"));
		assertEquals("Creeper Banner Pattern", resolve(null, GAME, "Creeper Pattern").item());
		assertEquals(Resolution.Status.AMBIGUOUS, resolve(null, GAME, "Banner Pattern").status());
	}

	@Test
	@DisplayName("every name maps to its id and back")
	void ids() {
		assertEquals("minecraft:iron_block", NAMES.idOf("Block of Iron"));
		assertEquals("Block of Iron", NAMES.nameOf("minecraft:iron_block"));
		assertNull(NAMES.idOf("Iron Block"), "an alias is not a name");
		assertNull(NAMES.nameOf("minecraft:air"));
	}

	@Test
	@DisplayName("with no catalog the game's names answer, exact and abbreviated")
	void noCatalog() {
		assertEquals("Diamond Sword", resolve(null, GAME, "Diamond Sword").item());
		assertEquals(Resolution.Status.EXACT, resolve(null, GAME, "Diamond Sword").status());
		assertEquals("Golden Chestplate", resolve(null, GAME, "Golden Chestplt").item());
		assertEquals(Resolution.Status.INFERRED, resolve(null, GAME, "Golden Chestplt").status());
	}

	@Test
	@DisplayName("an item also answers to its id's word order, as EMC signs it")
	void idWordOrder() {
		assertEquals("Block of Iron", resolve(null, GAME, "Iron Block").item());
	}

	@Test
	@DisplayName("Shopkeeper's spelling wins where it has one, and the game's names cover the rest")
	void catalogFirst() {
		Catalog shopkeeper = new Catalog(List.of(CatalogItem.of("Gold Chestplate"), new CatalogItem("Diamond Blade", List.of("Diamond Sword"))));

		assertEquals("Diamond Blade", resolve(shopkeeper, GAME, "Diamond Sword").item());
		assertEquals("Block of Iron", resolve(shopkeeper, GAME, "Iron Block").item());
	}

	@Test
	@DisplayName("a sign nothing can name stays unresolved, with no names at all or with both lists")
	void stillUnresolved() {
		assertEquals(Resolution.Status.UNRESOLVED, resolve(null, null, "Diamond Sword").status());
		assertEquals(Resolution.Status.UNRESOLVED, resolve(null, GAME, "Zzyzx Qwerty").status());
	}

	@Test
	@DisplayName("a container's contents still answer first")
	void containerFirst() {
		Resolution resolution = new LayeredResolver(null, new LearnedDictionary(), GAME)
				.resolve("Sword", List.of(CatalogItem.ofGameItem("Diamond Sword", "minecraft:diamond_sword")));

		assertEquals(Resolution.Status.CONFIRMED, resolution.status());
	}
}
