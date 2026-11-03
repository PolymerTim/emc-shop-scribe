package com.github.polymertim.emcshopscribe.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The game's own item names (D-51), built from what the player's Minecraft already holds: its item ids
 * and its English language file. Nothing is bundled.
 *
 * <p>Each item also answers to its id's word form, which is the order EMC's signs often use
 * ({@code minecraft:iron_block} is displayed "Block of Iron" and signed "Iron Block", D-40).
 *
 * <p><b>Items that share a display name are named by their id instead (D-52).</b> Every banner pattern
 * is displayed "Banner Pattern", every music disc "Music Disc" and every smithing template "Smithing
 * Template", with the difference in the tooltip. Keeping only one of each lost the rest: a scan of a
 * residence selling every item found 46 items unnameable and {@code Creeper Pattern} with no answer.
 * Named "Creeper Banner Pattern", "Music Disc 13" and so on, each is one item with one name. The shared
 * display name is deliberately not kept as an alias: an alias is an exact hit for whichever item claimed
 * it first, and a sign saying only "Banner Pattern" should come out ambiguous, as it is.
 */
public final class GameNames {

	private final Catalog catalog;
	private final Map<String, String> idByName;
	private final Map<String, String> nameById;

	private GameNames(Catalog catalog, Map<String, String> idByName, Map<String, String> nameById) {
		this.catalog = catalog;
		this.idByName = idByName;
		this.nameById = nameById;
	}

	/**
	 * {@return the game's names, or null when nothing could be named}
	 *
	 * @param itemIds every item's id, such as {@code minecraft:diamond_sword}
	 * @param english the language file's entries, such as {@code item.minecraft.diamond_sword}
	 */
	public static GameNames of(Collection<String> itemIds, Map<String, String> english) {
		Map<String, String> displayed = new LinkedHashMap<>();
		Map<String, Integer> sharing = new HashMap<>();

		for (String id : itemIds) {
			String key = id.replace(':', '.');
			String name = english.getOrDefault("item." + key, english.get("block." + key));

			if (name != null && !id.equals("minecraft:air")) {
				displayed.put(id, name);
				sharing.merge(Catalog.normalize(name), 1, Integer::sum);
			}
		}

		List<CatalogItem> items = new ArrayList<>();
		Map<String, String> idByName = new HashMap<>();
		Map<String, String> nameById = new HashMap<>();

		for (Map.Entry<String, String> entry : displayed.entrySet()) {
			String id = entry.getKey();
			String shown = entry.getValue();
			boolean shared = sharing.get(Catalog.normalize(shown)) > 1;
			String name = shared ? titleCase(CatalogItem.nameFormOf(id)) : shown;
			CatalogItem item = shared ? CatalogItem.of(name) : CatalogItem.ofGameItem(shown, id);

			items.add(item);
			idByName.put(Catalog.normalize(name), id);
			nameById.put(id, name);
		}

		return items.isEmpty() ? null : new GameNames(new Catalog(items), Map.copyOf(idByName), Map.copyOf(nameById));
	}

	/** {@return the names as a catalog to resolve signs against} */
	public Catalog catalog() {
		return catalog;
	}

	/** {@return the id of the item with this name, or null} The name must be one of {@link #catalog()}'s. */
	public String idOf(String name) {
		return name == null ? null : idByName.get(Catalog.normalize(name));
	}

	/** {@return this id's item name, or null when the game names no such item} */
	public String nameOf(String id) {
		return id == null ? null : nameById.get(id);
	}

	private static String titleCase(String words) {
		StringBuilder out = new StringBuilder(words.length());

		for (String word : words.split(" ")) {
			if (!out.isEmpty()) {
				out.append(' ');
			}

			out.append(word.substring(0, 1).toUpperCase(Locale.ROOT)).append(word.substring(1));
		}

		return out.toString();
	}
}
