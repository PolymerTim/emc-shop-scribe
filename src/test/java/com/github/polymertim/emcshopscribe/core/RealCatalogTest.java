package com.github.polymertim.emcshopscribe.core;

import static com.github.polymertim.emcshopscribe.core.CoreTestSupport.assertResolution;
import static com.github.polymertim.emcshopscribe.core.CoreTestSupport.realCatalogPath;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Resolution against the REAL 1,878-item catalog — every shop sign transcribed from the
 * owner's res on 2026-07-19 (research/sign-ground-truth.md) must come back with the item
 * the owner says is actually in that shop.
 *
 * <p>The catalog file is never bundled (D-06): it is read from the sibling EMC Shopkeeper
 * checkout, or from {@code -Demcscribe.catalog=<path>}. Absent ⇒ this class skips, which is
 * the graceful-degradation case the mod itself must also handle.
 */
class RealCatalogTest {

	private static NameResolver resolver;
	private static Catalog catalog;

	@BeforeAll
	static void loadCatalog() throws Exception {
		Path path = realCatalogPath();
		assumeTrue(Files.exists(path), "real items.xml not found at " + path.toAbsolutePath()
				+ " — skipping real-catalog checks (set -Demcscribe.catalog=<path> to point elsewhere)");
		catalog = Catalog.loadItemsXml(path);
		resolver = new NameResolver(catalog, new LearnedDictionary());
	}

	@Test
	@DisplayName("the catalog loads with the expected order of magnitude")
	void catalogLoads() {
		assertTrue(catalog.size() >= 1800, "expected >= 1800 items, got " + catalog.size());
	}

	@ParameterizedTest(name = "{0} → {1}")
	@MethodSource("groundTruthSigns")
	@DisplayName("every 2026-07-19 ground-truth sign resolves to the right item")
	void groundTruthResolves(String signText, String expectedItem) {
		Resolution actual = resolver.resolve(signText);
		assertTrue(actual.status() == Resolution.Status.EXACT || actual.status() == Resolution.Status.INFERRED,
				"'" + signText + "' resolved " + actual.status() + "/" + actual.item()
						+ (actual.candidates().isEmpty() ? "" : " candidates=" + actual.candidates()));
		assertEquals(expectedItem, actual.item(), "'" + signText + "' (" + actual.status() + ")");
	}

	/**
	 * The stained-glass rows expect EMC's short form as the ANSWER, not the Mojang name:
	 * the catalog's canonical names came from EMC's own rupee-history spellings, so
	 * "Lime Glass" is the catalog item and "Lime Stained Glass" its alias (2026-07-19 note
	 * in sign-grammar.md §5). The inference path stays covered by NameResolverTest.
	 */
	static Stream<Arguments> groundTruthSigns() {
		return Stream.of(
				Arguments.of("Lime Gl Tcotta", "Lime Glazed Terracotta"),
				Arguments.of("Green Gl Tcotta", "Green Glazed Terracotta"),
				Arguments.of("Cyan Gl Tcotta", "Cyan Glazed Terracotta"),
				Arguments.of("Lt Blue Gl Tcotta", "Light Blue Glazed Terracotta"),
				Arguments.of("Blue Gl Tcotta", "Blue Glazed Terracotta"),
				Arguments.of("Purple Gl Tcotta", "Purple Glazed Terracotta"),
				Arguments.of("Magenta Gl Tcotta", "Magenta Glazed Terracotta"),
				Arguments.of("Pink Gl Tcotta", "Pink Glazed Terracotta"),
				Arguments.of("Lime Glass", "Lime Glass"),
				Arguments.of("Green Glass", "Green Glass"),
				Arguments.of("Cyan Glass", "Cyan Glass"),
				Arguments.of("Light Blue Glass", "Light Blue Glass"),
				Arguments.of("Blue Glass", "Blue Glass"),
				Arguments.of("Purple Glass", "Purple Glass"),
				Arguments.of("Magenta Glass", "Magenta Glass"),
				Arguments.of("Pink Glass", "Pink Glass"),
				Arguments.of("Lime Con Pwdr", "Lime Concrete Powder"),
				Arguments.of("Green Con Pwdr", "Green Concrete Powder"),
				Arguments.of("Cyan Con Pwdr", "Cyan Concrete Powder"),
				Arguments.of("Lt Blue Con Pwdr", "Light Blue Concrete Powder"),
				Arguments.of("Blue Con Pwdr", "Blue Concrete Powder"),
				Arguments.of("Purple Con Pwdr", "Purple Concrete Powder"),
				Arguments.of("Magenta Con Pwdr", "Magenta Concrete Powder"),
				Arguments.of("Pink Con Pwdr", "Pink Concrete Powder"),
				Arguments.of("Polishd Deepslate", "Polished Deepslate"),
				Arguments.of("Cr Deepslt Tiles", "Cracked Deepslate Tiles"),
				Arguments.of("Cr Deepslt Bricks", "Cracked Deepslate Bricks"),
				Arguments.of("Chiseld Deepslate", "Chiseled Deepslate"),
				Arguments.of("Cobbld Deepslate", "Cobbled Deepslate"),
				Arguments.of("Dpslt Lapis Ore", "Deepslate Lapis Lazuli Ore"));
	}

	@Test
	@DisplayName("unabbreviated sign names hit the catalog exactly")
	void unabbreviatedNamesAreExact() {
		assertResolution(resolver, "Deepslate", Resolution.Status.EXACT, "Deepslate");
		assertResolution(resolver, "Deepslate Tiles", Resolution.Status.EXACT, "Deepslate Tiles");
		assertResolution(resolver, "Deepslate Bricks", Resolution.Status.EXACT, "Deepslate Bricks");
		assertResolution(resolver, "Spruce Sign", Resolution.Status.EXACT, "Spruce Sign");
	}

	@Test
	@DisplayName("the real catalog's generic Splash Potion does not silently win over the typed ones")
	void splashPotionStaysAmbiguous() {
		Resolution lossy = resolver.resolve("Splash Potion");
		assertEquals(Resolution.Status.AMBIGUOUS, lossy.status());
		assertTrue(lossy.candidates().size() >= 3, "expected the potion family, got " + lossy.candidates());
	}
}
