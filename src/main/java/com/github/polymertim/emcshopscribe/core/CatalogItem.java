package com.github.polymertim.emcshopscribe.core;

import java.util.List;

/** One catalog item: canonical display name plus alias name forms. */
public record CatalogItem(String name, List<String> aliases) {

	public static CatalogItem of(String name) {
		return new CatalogItem(name, List.of());
	}

	/**
	 * {@return an item exactly as the game reports it — its display name, plus the name form implied
	 * by its Minecraft id}
	 *
	 * <p><b>Why the id is worth carrying (the owner's observation, 2026-08-13).</b> Minecraft gives an
	 * item two names, and EMC's sign vocabulary does not consistently follow either. A gold block is
	 * displayed as <b>Block of Gold</b> but its id is <b>{@code minecraft:gold_block}</b>, and EMC's
	 * signs say <b>Gold Block</b> — the id's word order, not the display name's. Measured over 224 real
	 * shops: the sign text matched both forms 131 times, the id form alone 5 times, and the display
	 * name alone <b>never</b>.
	 *
	 * <p>So the id form is an <b>alias, never a replacement</b>. {@link Catalog} indexes every real
	 * name before any alias, so a display name can never lose to one of these, and adding them can
	 * only ever turn a miss into a match.
	 */
	public static CatalogItem ofGameItem(String displayName, String itemId) {
		String fromId = nameFormOf(itemId);

		return fromId == null || fromId.equalsIgnoreCase(displayName)
				? of(displayName)
				: new CatalogItem(displayName, List.of(fromId));
	}

	/** {@code minecraft:gold_block} → {@code gold block}; null when there is no usable id. */
	public static String nameFormOf(String itemId) {
		if (itemId == null || itemId.isBlank()) {
			return null;
		}

		int colon = itemId.indexOf(':');
		String path = colon < 0 ? itemId : itemId.substring(colon + 1);
		String words = path.replace('_', ' ').trim();

		return words.isEmpty() ? null : words;
	}
}
