package com.github.polymertim.emcshopscribe.core;

import static com.github.polymertim.emcshopscribe.core.CoreTestSupport.assertResolution;
import static com.github.polymertim.emcshopscribe.core.CoreTestSupport.fixtureCatalog;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Name resolution (sign-grammar.md §4) against the synthetic fixture catalog. */
class NameResolverTest {

	private NameResolver resolver;

	@BeforeEach
	void setUp() {
		resolver = new NameResolver(fixtureCatalog(), new LearnedDictionary());
	}

	@Test
	@DisplayName("exact matches, case-insensitively, on names and aliases")
	void exactMatches() {
		assertResolution(resolver, "Deepslate", Resolution.Status.EXACT, "Deepslate");
		assertResolution(resolver, "deepslate tiles", Resolution.Status.EXACT, "Deepslate Tiles");
		assertResolution(resolver, "Acacia Fence Gate", Resolution.Status.EXACT, "Acacia Gate");
	}

	@Test
	@DisplayName("EMC shorthand infers back to the full item name")
	void inferenceFromShorthand() {
		assertResolution(resolver, "Lime Gl Tcotta", Resolution.Status.INFERRED, "Lime Glazed Terracotta");
		assertResolution(resolver, "Light Blue Gl Tcotta", Resolution.Status.INFERRED, "Light Blue Glazed Terracotta");
		assertResolution(resolver, "Lt Blue Gl Tcotta", Resolution.Status.INFERRED, "Light Blue Glazed Terracotta");
		assertResolution(resolver, "Lime Con Pwdr", Resolution.Status.INFERRED, "Lime Concrete Powder");
		assertResolution(resolver, "Polishd Deepslate", Resolution.Status.INFERRED, "Polished Deepslate");
		assertResolution(resolver, "Cr Deepslt Tiles", Resolution.Status.INFERRED, "Cracked Deepslate Tiles");
		assertResolution(resolver, "Cr Deepslt Bricks", Resolution.Status.INFERRED, "Cracked Deepslate Bricks");
		assertResolution(resolver, "Chiseld Deepslate", Resolution.Status.INFERRED, "Chiseled Deepslate");
		assertResolution(resolver, "Cobbld Deepslate", Resolution.Status.INFERRED, "Cobbled Deepslate");
	}

	@Test
	@DisplayName("T03/T04 — dropped words infer to the item ending in the last sign word, not the Pane")
	void lastWordPreferenceBeatsThePaneTrap() {
		assertResolution(resolver, "Lime Glass", Resolution.Status.INFERRED, "Lime Stained Glass");
		assertResolution(resolver, "Light Blue Glass", Resolution.Status.INFERRED, "Light Blue Stained Glass");
	}

	@Test
	@DisplayName("T11 — whole dropped words in the middle (Lazuli) still align")
	void droppedMiddleWord() {
		assertResolution(resolver, "Dpslt Lapis Ore", Resolution.Status.INFERRED, "Deepslate Lapis Lazuli Ore");
	}

	@Test
	@DisplayName("T27 — an identity-lossy sign name is AMBIGUOUS over its whole family, never EXACT")
	void identityLossyNamesAreDemoted() {
		Resolution lossy = resolver.resolve("Splash Potion");
		assertEquals(Resolution.Status.AMBIGUOUS, lossy.status());
		assertTrue(lossy.candidates().contains("Splash Potion of Healing"), "healing missing from " + lossy.candidates());
		assertTrue(lossy.candidates().contains("Splash Potion of Poison"), "poison missing from " + lossy.candidates());
	}

	@Test
	@DisplayName("T26 — # text is CUSTOM; nonsense is UNRESOLVED; neither guesses")
	void neverSilentlyGuesses() {
		assertResolution(resolver, "#Best Deals Here", Resolution.Status.CUSTOM, null);
		assertResolution(resolver, "Zebra Crossing", Resolution.Status.UNRESOLVED, null);
	}

	@Test
	@DisplayName("without a catalog everything degrades to UNRESOLVED rather than failing")
	void gracefulWithoutCatalog() {
		NameResolver noCatalog = new NameResolver(null, new LearnedDictionary());
		assertResolution(noCatalog, "Deepslate", Resolution.Status.UNRESOLVED, null);
	}

	@Test
	@DisplayName("an item's id is a second name for it, and EMC's signs sometimes use that one (D-40)")
	void theItemIdIsASecondName() {
		LearnedDictionary dictionary = new LearnedDictionary();
		NameResolver resolver = new NameResolver(CoreTestSupport.fixtureCatalog(), dictionary);

		// Minecraft displays this as "Block of Gold"; its id is minecraft:gold_block; EMC signs it
		// "Gold Block". Nothing in the display name can be aligned to the sign, because the words are
		// in the other order.
		Resolution byName = resolver.resolveWithContainer("Gold Block", List.of("Block of Gold"));
		assertNotEquals(Resolution.Status.CONFIRMED, byName.status(), "the display name alone cannot match");

		Resolution byId = resolver.resolveWithContainerItems("Gold Block",
				List.of(CatalogItem.ofGameItem("Block of Gold", "minecraft:gold_block")));

		assertEquals(Resolution.Status.CONFIRMED, byId.status());
		assertEquals("Block of Gold", byId.item(), "the item keeps its real name; the id is only a way in");
	}

	@Test
	@DisplayName("the id is an alias, so a display name can never lose to one")
	void theDisplayNameKeepsPrecedence() {
		NameResolver resolver = new NameResolver(null, null);

		// A container holding two items where one's id form collides with the other's display name.
		// The real name must win, or an id could rename an item that was never ambiguous.
		List<CatalogItem> items = List.of(
				CatalogItem.ofGameItem("Gold Block", "minecraft:some_other_thing"),
				CatalogItem.ofGameItem("Block of Gold", "minecraft:gold_block"));

		Resolution resolution = resolver.resolveWithContainerItems("Gold Block", items);

		assertEquals("Gold Block", resolution.item(), "the item actually called Gold Block wins");
	}

	@Test
	@DisplayName("an id that adds nothing adds no alias")
	void redundantIdsAddNothing() {
		assertTrue(CatalogItem.ofGameItem("Andesite", "minecraft:andesite").aliases().isEmpty());
		assertEquals("gold block", CatalogItem.nameFormOf("minecraft:gold_block"));
		assertEquals("gold block", CatalogItem.nameFormOf("gold_block"));
		assertEquals(null, CatalogItem.nameFormOf(null));
	}

	@Test
	@DisplayName("without a catalog the dictionary still answers — remembering does not need items.xml")
	void dictionaryWorksWithoutACatalog() {
		// Found while seeding the shipped dictionary: the no-catalog check used to sit above the dictionary lookup, so a player
		// with no items.xml could confirm a name from their own barrel, have it written to their
		// dictionary, and still be told the next sign was unresolvable — and the shipped seed was
		// inert for exactly the installs it exists to help. The catalog is optional (D-06).
		LearnedDictionary dictionary = new LearnedDictionary();
		dictionary.teach("Dpslt Lapis Ore", "Deepslate Lapis Lazuli Ore");

		NameResolver noCatalog = new NameResolver(null, dictionary);

		assertResolution(noCatalog, "Dpslt Lapis Ore", Resolution.Status.LEARNED, "Deepslate Lapis Lazuli Ore");
		assertResolution(noCatalog, "Something Never Seen", Resolution.Status.UNRESOLVED, null);
	}

	@Test
	@DisplayName("a taught pair resolves as LEARNED, normalized for case and spacing")
	void learnedDictionaryLookup() {
		LearnedDictionary dictionary = new LearnedDictionary();
		dictionary.teach("XyZzy  Sign", "Stone");
		NameResolver taught = new NameResolver(fixtureCatalog(), dictionary);
		assertResolution(taught, "xyzzy sign", Resolution.Status.LEARNED, "Stone");
	}

	@Test
	@DisplayName("the container confirms the item and teaches the dictionary (§1 step 5)")
	void containerConfirms() {
		LearnedDictionary dictionary = new LearnedDictionary();
		NameResolver resolver = new NameResolver(CoreTestSupport.fixtureCatalog(), dictionary);

		Resolution resolution = resolver.resolveWithContainer("Cr Deepslt Tiles", List.of("Cracked Deepslate Tiles"));

		assertEquals(Resolution.Status.CONFIRMED, resolution.status());
		assertEquals("Cracked Deepslate Tiles", resolution.item());
		assertEquals("Cracked Deepslate Tiles", dictionary.lookup("Cr Deepslt Tiles").orElse(null),
				"a confirmation should teach the dictionary — that is the self-improving loop");
	}

	@Test
	@DisplayName("an identity-lossy sign is resolvable ONLY from the container (T27's escape hatch)")
	void containerResolvesLossyNames() {
		NameResolver resolver = new NameResolver(CoreTestSupport.fixtureCatalog(), new LearnedDictionary());

		assertResolution(resolver, "Splash Potion", Resolution.Status.AMBIGUOUS, null);

		Resolution confirmed = resolver.resolveWithContainer("Splash Potion", List.of("Splash Potion of Healing"));
		assertEquals(Resolution.Status.CONFIRMED, confirmed.status());
		assertEquals("Splash Potion of Healing", confirmed.item());
	}

	@Test
	@DisplayName("two signs on one container each confirm their own item (D-19)")
	void twoSignsOneContainer() {
		NameResolver resolver = new NameResolver(CoreTestSupport.fixtureCatalog(), new LearnedDictionary());
		List<String> contents = List.of("Cracked Deepslate Tiles", "Lime Concrete Powder");

		assertEquals("Cracked Deepslate Tiles", resolver.resolveWithContainer("Cr Deepslt Tiles", contents).item());
		assertEquals("Lime Concrete Powder", resolver.resolveWithContainer("Lime Con Pwdr", contents).item());
	}

	@Test
	@DisplayName("D-29 — a guess from the container never overrules an exact name on the sign")
	void containerGuessDoesNotOverruleTheSign() {
		LearnedDictionary dictionary = new LearnedDictionary();
		NameResolver resolver = new NameResolver(CoreTestSupport.fixtureCatalog(), dictionary);

		// The real case, 1336,67,1262 on utopia: the sign says Honey Block and the barrel holds
		// Honeycomb Blocks, because the owner had the two barrels swapped. Word-alignment matches
		// them ("honey" ⊆ "honeycomb"), and before 4.4 that came back CONFIRMED Honeycomb Block.
		Resolution resolution = resolver.resolveWithContainer("Honey Block", List.of("Honeycomb Block"));

		assertEquals(Resolution.Status.EXACT, resolution.status(), "the sign named a catalog item outright");
		assertEquals("Honey Block", resolution.item());
		assertTrue(resolution.note() != null && resolution.note().contains("nothing to sell"),
				"an EMC sign only sells its own item, so this shop is out of stock: " + resolution.note());
		assertTrue(dictionary.lookup("Honey Block").isEmpty(),
				"a mismatch must never be taught — a wrong pair keeps resolving wrongly with no container open");
	}

	@Test
	@DisplayName("D-29 — an EXACT hit from the container still confirms; only guesses are refused")
	void exactContainerHitStillConfirms() {
		NameResolver resolver = new NameResolver(CoreTestSupport.fixtureCatalog(), new LearnedDictionary());

		// Two independent sources naming the same item is the opposite of the case above.
		Resolution resolution = resolver.resolveWithContainer("Honey Block", List.of("Honey Block"));

		assertEquals(Resolution.Status.CONFIRMED, resolution.status());
		assertEquals("Honey Block", resolution.item());
	}

	@Test
	@DisplayName("D-29 — EMC's own shorthand is not a mismatch, so a truncated sign still confirms")
	void truncatedSignTextIsNotAMismatch() {
		NameResolver resolver = new NameResolver(CoreTestSupport.fixtureCatalog(), new LearnedDictionary());

		// The false alarm the first version of 4.4 produced, found by replaying 229 real captures.
		// To the code this is the same shape as Honey Block — an exact catalog name on the sign, a
		// different catalog item inferred from the container — but "Red Nether Brick" is EMC's
		// shorthand for the block, with the end of the name lopped off, and that shop sells fine.
		Resolution resolution = resolver.resolveWithContainer("Red Nether Brick", List.of("Red Nether Bricks"));

		assertEquals(Resolution.Status.CONFIRMED, resolution.status(),
				"warning about a working shop would teach the owner to ignore the warning");
		assertEquals("Red Nether Brick Block", resolution.item());
	}

	@Test
	@DisplayName("the catalog's own spelling still wins when the container reports Minecraft's (D-23)")
	void catalogSpellingSurvives() {
		NameResolver resolver = new NameResolver(CoreTestSupport.fixtureCatalog(), new LearnedDictionary());

		Resolution emerald = resolver.resolveWithContainer("Block of Emerald", List.of("Block of Emerald"));

		assertEquals(Resolution.Status.CONFIRMED, emerald.status());
		assertEquals("Emerald Block", emerald.item());
	}

	@Test
	@DisplayName("a container that cannot decide falls back to the catalog and says why")
	void containerFallsBack() {
		NameResolver resolver = new NameResolver(CoreTestSupport.fixtureCatalog(), new LearnedDictionary());

		// Restocked with the wrong thing, or sold out and refilled with something else: the sign
		// still resolves the ordinary way, and nothing in the box gets picked just for being there.
		Resolution resolution = resolver.resolveWithContainer("Cr Deepslt Tiles", List.of("Stone", "Cobblestone"));

		assertEquals(Resolution.Status.INFERRED, resolution.status());
		assertEquals("Cracked Deepslate Tiles", resolution.item());
		assertTrue(resolution.note() != null && resolution.note().contains("no item in the container"),
				"the record should say the container did not confirm it: " + resolution.note());
	}

	@Test
	@DisplayName("an empty container changes nothing about ordinary resolution")
	void emptyContainerIsNeutral() {
		NameResolver resolver = new NameResolver(CoreTestSupport.fixtureCatalog(), new LearnedDictionary());

		assertEquals(Resolution.Status.EXACT, resolver.resolveWithContainer("Deepslate Tiles", List.of()).status());
	}

	@Test
	@DisplayName("of two names that fit equally, whole words win, then words the sign's words start, and a tie that survives stays one (D-52)")
	void prefixBreaksTies() {
		NameResolver resolver = new NameResolver(new Catalog(List.of(
				CatalogItem.of("Waxed Copper Grate"), CatalogItem.of("Weathered Copper Grate"),
				CatalogItem.of("Waxed Chiseled Copper"), CatalogItem.of("Weathered Chiseled Copper"),
				CatalogItem.of("Smooth Stone Slab"), CatalogItem.of("Smooth Sandstone Slab"),
				CatalogItem.of("Flow Banner Pattern"), CatalogItem.of("Flower Banner Pattern"))), null);

		assertEquals("Weathered Copper Grate", resolver.resolve("We Copper Grate").item());
		assertEquals("Flow Banner Pattern", resolver.resolve("Flow Pattern").item());
		assertEquals("Flower Banner Pattern", resolver.resolve("Flower Pattern").item());
		assertEquals("Smooth Stone Slab", resolver.resolve("Smth Stone Slab").item());
		assertEquals(Resolution.Status.AMBIGUOUS, resolver.resolve("W Chisel Copper").status());
	}

	@Test
	@DisplayName("a one-word sign must be a name's last word, so Cold is no Cobbled Deepslate (D-52)")
	void oneWordMustEndTheName() {
		NameResolver resolver = new NameResolver(new Catalog(List.of(
				CatalogItem.of("Cobbled Deepslate"), CatalogItem.of("Warm Ocean Ruins Map"), CatalogItem.of("Phantom Membrane"))), null);

		assertEquals(Resolution.Status.UNRESOLVED, resolver.resolve("Cold").status());
		assertEquals(Resolution.Status.UNRESOLVED, resolver.resolve("Warm").status());
		assertEquals("Phantom Membrane", resolver.resolve("Membrane").item());
	}

	@Test
	@DisplayName("the learned dictionary survives a save/load round-trip")
	void learnedDictionaryPersists() throws Exception {
		LearnedDictionary dictionary = new LearnedDictionary();
		dictionary.teach("XyZzy  Sign", "Stone");

		Path file = Files.createTempFile("shopscribe-dict", ".properties");
		try {
			dictionary.save(file);
			LearnedDictionary reloaded = LearnedDictionary.load(file);
			assertEquals(1, reloaded.size());
			assertEquals("Stone", reloaded.lookup("XYZZY SIGN").orElse(null));
		} finally {
			Files.deleteIfExists(file);
		}
	}
}
