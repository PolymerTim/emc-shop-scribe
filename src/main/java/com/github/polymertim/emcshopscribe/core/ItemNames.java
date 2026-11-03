package com.github.polymertim.emcshopscribe.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The names an export row gives a sign's item (D-52): Minecraft's name and id, and EMC Shopkeeper's name
 * when the player has its catalog. The sign's own text travels beside them, so a row always says what
 * was actually there.
 *
 * <p><b>Minecraft's name is found first, and Shopkeeper's separately.</b> Capture resolves against
 * Shopkeeper's catalog first, because the inventory file is for Shopkeeper (D-51), and that order is
 * kept there. For every other file it is the wrong order. A scan of a residence selling nearly every
 * item found Shopkeeper-first naming wrong six times where the game's names were wrong twice: its
 * aliases fold {@code Chicken} into Cooked Chicken, {@code Melon} into Melon Slice and {@code Tall Grass}
 * into Short Grass, though the same residence signs each pair separately. So the game's names answer
 * first, and Shopkeeper's catalog answers what they cannot, such as EMC's own items.
 *
 * <p>Worked out when a file is written, not stored: old records get the same names as new ones, and a
 * better resolver improves every export at once. The stored resolution stays in the log as what the mod
 * thought at the time.
 */
public final class ItemNames {

	/**
	 * @param minecraftName  null when the game names no such item
	 * @param minecraftId    such as {@code minecraft:golden_chestplate}; null when there is no Minecraft name
	 * @param shopkeeperName null without Shopkeeper's catalog, or when it does not know the item
	 * @param status         how the first name found was found; null for a sign that sells no named item
	 * @param candidates     the items an ambiguous sign could be, empty otherwise
	 */
	public record Names(String minecraftName, String minecraftId, String shopkeeperName,
			Resolution.Status status, List<String> candidates) {

		public static final Names NONE = new Names(null, null, null, null, List.of());
	}

	/** Names nothing, which leaves a file's name columns blank and the rest of it intact. */
	public static final ItemNames NONE = new ItemNames(null, null, null);

	private final GameNames game;
	private final NameResolver gameResolver;
	private final NameResolver gameAlone;
	private final Catalog keeper;
	private final NameResolver keeperResolver;

	/**
	 * @param game       the game's names, or null
	 * @param keeper     Shopkeeper's catalog, or null
	 * @param dictionary read, never taught: writing a file must not change what the mod has learned
	 */
	public ItemNames(GameNames game, Catalog keeper, LearnedDictionary dictionary) {
		this.game = game;
		this.gameResolver = game == null ? null : new NameResolver(game.catalog(), dictionary);
		this.gameAlone = game == null ? null : new NameResolver(game.catalog(), null);
		this.keeper = keeper;
		this.keeperResolver = keeper == null ? null : new NameResolver(keeper, dictionary);
	}

	/** {@return the names for this record's sign, or {@link Names#NONE} when it is not a shop selling one item} */
	public Names of(CaptureRecord record) {
		ParsedSign parse = record.parse();

		if (parse == null || parse.kind() != ParsedSign.Kind.SHOP || (game == null && keeper == null)) {
			return Names.NONE;
		}

		String text = parse.itemText();
		Found minecraft = fromContainer(text, record);

		if (minecraft == null) {
			minecraft = fromSign(text);
		}

		Resolution shopkeeper = shopkeeper(text, minecraft);

		// Shopkeeper's catalog may name what the game could not, and the game may know it by that name.
		if (minecraft.name() == null && shopkeeper != null && game != null && game.idOf(shopkeeper.item()) != null) {
			minecraft = new Found(shopkeeper, game.nameOf(game.idOf(shopkeeper.item())), game.idOf(shopkeeper.item()));
		}

		Resolution how = minecraft.name() != null || shopkeeper == null ? minecraft.how() : shopkeeper;

		return new Names(minecraft.name(), minecraft.id(), shopkeeper == null ? null : shopkeeper.item(),
				how.status(), how.status() == Resolution.Status.AMBIGUOUS ? how.candidates() : List.of());
	}

	private record Found(Resolution how, String name, String id) {
	}

	/**
	 * {@return the item a container proved, named the game's way, or null when none did}
	 *
	 * <p>Only a capture the container confirmed counts, and the container's stacks carry their ids, so
	 * this is the one name that rests on more than the sign. The match is made again because the record
	 * stores the item in whatever spelling capture used.
	 */
	private Found fromContainer(String text, CaptureRecord record) {
		CaptureRecord.ContainerSnapshot box = record.container();
		Resolution stored = record.resolve();

		if (box == null || stored == null || stored.status() != Resolution.Status.CONFIRMED) {
			return null;
		}

		Map<String, String> idByName = new LinkedHashMap<>();
		List<CatalogItem> present = new ArrayList<>();

		for (CaptureRecord.ItemStack stack : box.contents()) {
			String name = game == null || game.nameOf(stack.id()) == null ? stack.name() : game.nameOf(stack.id());

			if (name != null && !name.isBlank() && idByName.putIfAbsent(Catalog.normalize(name), stack.id()) == null) {
				present.add(CatalogItem.ofGameItem(name, stack.id()));
			}
		}

		Resolution inBox = new NameResolver(new Catalog(present), null).resolve(text);

		return inBox.item() == null ? null
				: new Found(Resolution.confirmed(inBox.item()), inBox.item(), idByName.get(Catalog.normalize(inBox.item())));
	}

	private Found fromSign(String text) {
		if (gameResolver == null) {
			return new Found(Resolution.unresolved("no game names loaded"), null, null);
		}

		Resolution named = gameResolver.resolve(text);

		// The player's own dictionary stores names in the spelling capture used, which is Shopkeeper's when
		// it has the catalog. A name the game does not know is not a Minecraft name, so ask the game alone.
		if (named.item() != null && game.idOf(named.item()) == null) {
			named = gameAlone.resolve(text);
		}

		return new Found(named, named.item(), game.idOf(named.item()));
	}

	/**
	 * {@return Shopkeeper's name for the item, or null}
	 *
	 * <p>Its name for the item the game found, when its catalog knows that name or the id's word form.
	 * Otherwise its own reading of the sign, unless that reading is a different item the game knows,
	 * which is how {@code Cod} came out as Conduit.
	 */
	private Resolution shopkeeper(String text, Found minecraft) {
		if (keeper == null) {
			return null;
		}

		if (minecraft.name() != null) {
			Optional<CatalogItem> same = keeper.exact(minecraft.name());

			if (same.isEmpty() && minecraft.id() != null) {
				same = keeper.exact(CatalogItem.nameFormOf(minecraft.id()));
			}

			if (same.isPresent()) {
				return Resolution.exact(same.get().name());
			}
		}

		Resolution read = keeperResolver.resolve(text);

		if (read.item() == null) {
			return null;
		}

		String readId = game == null ? null : game.idOf(read.item());

		return minecraft.name() != null && readId != null && !readId.equals(minecraft.id()) ? null : read;
	}
}
