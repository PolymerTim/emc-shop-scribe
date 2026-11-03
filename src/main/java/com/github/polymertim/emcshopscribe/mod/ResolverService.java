package com.github.polymertim.emcshopscribe.mod;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import com.github.polymertim.emcshopscribe.core.CaptureRecord;
import com.github.polymertim.emcshopscribe.core.Catalog;
import com.github.polymertim.emcshopscribe.core.CatalogItem;
import com.github.polymertim.emcshopscribe.core.ContainerCapture;
import com.github.polymertim.emcshopscribe.core.GameNames;
import com.github.polymertim.emcshopscribe.core.ItemNames;
import com.github.polymertim.emcshopscribe.core.LayeredResolver;
import com.github.polymertim.emcshopscribe.core.LearnedDictionary;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Name resolution for the capture path: the item catalog, the learned dictionary, and the rule that
 * a linked container's contents get the first say (docs/specs/capture-and-export.md §1 step 5).
 *
 * <p>The catalog is a locally installed EMC Shopkeeper's {@code items.xml}, read at runtime and
 * <b>never bundled</b> (D-06). Its path is the config's {@code catalog.path}, or else
 * {@code <game dir>/emcshopscribe/items.xml}; the {@code emcscribe.catalog} system property
 * overrides both, which is how the tests and the dev probes point at a copy. Absent or unreadable is
 * a supported state, not an error, which is the graceful degradation D-06 asks for.
 *
 * <p>Behind it stand the game's own item names (D-51), read from the English language file inside the
 * player's own Minecraft, so they are never bundled either and every Minecraft update brings its new
 * items. English whatever language the game is set to, because signs are in English.
 */
public final class ResolverService {

	private static final Logger LOGGER = LoggerFactory.getLogger(EmcShopScribeClient.MOD_ID);

	private static final String CATALOG_PROPERTY = "emcscribe.catalog";

	private static final String ENGLISH = "/assets/minecraft/lang/en_us.json";

	private static boolean loaded;
	private static Catalog catalog;
	private static LearnedDictionary dictionary;
	private static LayeredResolver resolver;
	private static GameNames gameNames;
	private static Path dictionaryFile;

	private ResolverService() {
	}

	/**
	 * {@return a resolver bound to this client's catalog and dictionary}
	 *
	 * <p>Resolution deliberately matches against the item <b>type</b> names in the container, taken
	 * from each stack's id rather than from its display name: a renamed stack would otherwise teach
	 * the dictionary somebody's nickname for an item. The record still keeps the display name.
	 *
	 * <p>The dictionary is written out whenever resolving <b>changed</b> it, not whenever it grew
	 *: correcting a name it already knew leaves the size alone, so a save-when-it-grew
	 * rule kept the correction in memory and left the old answer on disk for the next launch to read.
	 */
	public static synchronized ContainerCapture.ItemResolver forClient(Minecraft client) {
		load(client);

		return (itemText, contents) -> {
			var resolution = resolver.resolve(itemText, typeItems(contents));

			if (dictionary.hasUnsavedChanges()) {
				save();
			}

			return resolution;
		};
	}

	/**
	 * {@return a mapping from a container's own item name to the catalog's spelling of it}
	 *
	 * <p>The export needs it to count stock. A record's resolved item is the catalog's name
	 * ("Lime Glass"), while the container reports Minecraft's ("Lime Stained Glass") — the very
	 * items EMC abbreviates on signs are the ones whose two names differ, so matching stock by name
	 * alone would find nothing exactly where it matters. With no catalog loaded this is the identity,
	 * which is also right: then both sides are already the game's own names.
	 */
	public static synchronized UnaryOperator<String> canonicalNames(Minecraft client) {
		load(client);
		Catalog loaded = catalog;

		return loaded == null
				? UnaryOperator.identity()
				: name -> loaded.exact(name).map(CatalogItem::name).orElse(name);
	}

	/** {@return the names an export gives each sign's item (D-52), from the same catalog, dictionary and game names} */
	public static synchronized ItemNames itemNames(Minecraft client) {
		load(client);
		return new ItemNames(gameNames, catalog, dictionary);
	}

	/**
	 * Loads the catalog and dictionary now if they are not loaded yet, so a status readout can say
	 * whether they are there instead of "not loaded yet, ask again after a capture". Read-only:
	 * nothing here creates a file, which keeps the recording-off promise (D-13/D-14) intact.
	 */
	public static synchronized void ensureLoaded(Minecraft client) {
		load(client);
	}

	/** {@return how many items the catalog holds, or 0 when none is loaded} */
	public static synchronized int catalogSize() {
		return catalog == null ? 0 : catalog.size();
	}

	/** {@return how many sign texts the learned dictionary knows} */
	public static synchronized int dictionarySize() {
		return dictionary == null ? 0 : dictionary.size();
	}

	/** {@return how many names the mod shipped with} The seed built by D-27. */
	public static synchronized int seedSize() {
		return dictionary == null ? 0 : dictionary.seedSize();
	}

	/** Drops the loaded state so the next capture re-reads the catalog (used on disconnect). */
	public static synchronized void reset() {
		loaded = false;
		catalog = null;
		dictionary = null;
		resolver = null;
		gameNames = null;
		dictionaryFile = null;
	}

	private static void load(Minecraft client) {
		if (loaded) {
			return;
		}

		Path modDir = client.gameDirectory.toPath().resolve(EmcShopScribeClient.MOD_ID);
		dictionaryFile = modDir.resolve("learned-names.properties");
		catalog = loadCatalog(modDir, ConfigService.get(client).catalogPath());
		dictionary = loadDictionary();
		gameNames = loadGameNames();
		resolver = new LayeredResolver(catalog, dictionary, gameNames == null ? null : gameNames.catalog());
		loaded = true;
	}

	private static Catalog loadCatalog(Path modDir, String configuredPath) {
		String override = System.getProperty(CATALOG_PROPERTY);
		String configured = override != null && !override.isBlank() ? override : configuredPath;
		Path file = configured != null && !configured.isBlank()
				? Path.of(configured)
				: modDir.resolve("items.xml");

		if (!Files.isReadable(file)) {
			LOGGER.info("No item catalog at {} — using the game's own item names", file);
			return null;
		}

		try {
			Catalog loaded = Catalog.loadItemsXml(file);
			LOGGER.info("Loaded {} catalog items from {}", loaded.size(), file);
			return loaded;
		} catch (Exception e) {
			LOGGER.warn("Could not read the item catalog at {} — continuing without it", file, e);
			return null;
		}
	}

	/** A failure here costs some names, never a capture. */
	private static GameNames loadGameNames() {
		try (InputStream english = Language.class.getResourceAsStream(ENGLISH)) {
			if (english == null) {
				LOGGER.warn("Could not find {} — continuing without the game's item names", ENGLISH);
				return null;
			}

			Map<String, String> names = new HashMap<>();
			Language.loadFromJson(english, names::put);
			List<String> ids = BuiltInRegistries.ITEM.keySet().stream().map(Identifier::toString).toList();
			GameNames loaded = GameNames.of(ids, names);
			LOGGER.info("Loaded {} of the game's own item names", loaded == null ? 0 : loaded.catalog().size());
			return loaded;
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not read the game's item names — continuing without them", e);
			return null;
		}
	}

	private static LearnedDictionary loadDictionary() {
		try {
			return LearnedDictionary.load(dictionaryFile);
		} catch (IOException e) {
			LOGGER.warn("Could not read {} — starting with an empty dictionary", dictionaryFile, e);
			return new LearnedDictionary();
		}
	}

	/** Persists a freshly taught name. A failed save costs the lesson, never the capture. */
	private static void save() {
		try {
			Files.createDirectories(dictionaryFile.getParent());
			dictionary.save(dictionaryFile);
		} catch (IOException e) {
			LOGGER.warn("Could not write the learned dictionary to {}", dictionaryFile, e);
		}
	}

	/**
	 * {@return the item types in the container, each with every name form it answers to}
	 *
	 * <p>The display name comes from the <b>registry</b> rather than the stack, so a renamed stack
	 * cannot teach the dictionary somebody's nickname; the item's <b>id</b> comes along as an alias,
	 * because EMC's sign vocabulary sometimes follows the id's word order rather than the display
	 * name's — {@code minecraft:gold_block} is displayed "Block of Gold" and signed "Gold Block"
	 * (D-40).
	 */
	private static List<CatalogItem> typeItems(List<CaptureRecord.ItemStack> contents) {
		List<CatalogItem> items = new ArrayList<>();

		for (CaptureRecord.ItemStack stack : contents) {
			Identifier id = Identifier.tryParse(stack.id());
			Item item = id == null ? null : BuiltInRegistries.ITEM.getValue(id);
			// getDefaultInstance() is a fresh stack of this item, never the player's, so the name is
			// still the registry's and a renamed stack still cannot reach the dictionary. 26.2 dropped
			// the no-argument Item.getName() this used to call.
			String name = item == null ? stack.name() : item.getDefaultInstance().getHoverName().getString();

			if (name != null && !name.isBlank()) {
				items.add(CatalogItem.ofGameItem(name, stack.id()));
			}
		}

		return items;
	}
}
