package com.github.polymertim.emcshopscribe.core;

import java.util.List;

/**
 * Which names answer a sign, in order (D-51): EMC Shopkeeper's catalog if the player has one, then the
 * game's own. With no catalog the game's names take its place.
 *
 * <p>Only a sign nothing could name falls through. An ambiguous answer stays ambiguous, because it means
 * the sign itself cannot say which item it sells, and a second list of names would only hide that.
 */
public final class LayeredResolver {

	private final NameResolver first;
	private final NameResolver fallback;

	/**
	 * @param catalog Shopkeeper's catalog, or null
	 * @param gameNames the game's own names ({@link GameNames}), or null
	 */
	public LayeredResolver(Catalog catalog, LearnedDictionary dictionary, Catalog gameNames) {
		first = new NameResolver(catalog != null ? catalog : gameNames, dictionary);
		fallback = catalog != null && gameNames != null ? new NameResolver(gameNames, dictionary) : null;
	}

	/** @param containerItems what the sign's container holds, empty when there is no container to look in */
	public Resolution resolve(String itemText, List<CatalogItem> containerItems) {
		Resolution answer = first.resolveWithContainerItems(itemText, containerItems);

		return answer.status() == Resolution.Status.UNRESOLVED && fallback != null
				? fallback.resolve(itemText)
				: answer;
	}
}
