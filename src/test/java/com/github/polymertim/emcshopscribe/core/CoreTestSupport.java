package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Fixtures and assertions shared by the core test classes. */
final class CoreTestSupport {

	private CoreTestSupport() {
	}

	/**
	 * A small hand-built catalog. Deliberately NOT the real one: it keeps the
	 * word-drop inference paths covered (the T03 Pane-vs-Glass trap) even though the
	 * real catalog happens to hold EMC's short forms as canonical names — see the
	 * 2026-07-19 note in docs/specs/sign-grammar.md §5.
	 */
	static Catalog fixtureCatalog() {
		List<CatalogItem> items = new ArrayList<>();
		for (String n : new String[] {
				"Lime Glazed Terracotta", "Green Glazed Terracotta", "Light Blue Glazed Terracotta",
				"Light Gray Glazed Terracotta", "Lime Stained Glass", "Lime Stained Glass Pane",
				"Light Blue Stained Glass", "Glass", "Glass Pane", "Lime Concrete Powder", "Lime Concrete",
				"Polished Deepslate", "Polished Deepslate Wall", "Cracked Deepslate Tiles",
				"Cracked Deepslate Bricks", "Chiseled Deepslate", "Deepslate", "Deepslate Tiles",
				"Deepslate Bricks", "Cobbled Deepslate", "Cobbled Deepslate Wall",
				"Deepslate Lapis Lazuli Ore", "Lapis Lazuli Ore", "Spruce Sign",
				"Splash Potion", "Splash Potion of Healing", "Splash Potion of Poison",
				"Stone", "Diamond Block", "Cobblestone",
				// From the owner's first real walk. Honey/Honeycomb is the pair that
				// exposed the defect: "honey" is a first-letter-preserving subsequence of
				// "honeycomb", so a barrel of the one infers to the other even though they are
				// unrelated items. "Red Nether Brick" is the case that looks identical to the
				// code and must NOT warn — EMC's shorthand for the block, lopped off the end.
				"Honey Block", "Honeycomb Block", "Red Nether Brick" }) {
			items.add(CatalogItem.of(n));
		}
		items.add(new CatalogItem("Acacia Gate", List.of("Acacia Fence Gate")));
		items.add(new CatalogItem("Red Nether Brick Block", List.of("Red Nether Bricks")));
		items.add(new CatalogItem("Emerald Block", List.of("Block of Emerald")));
		return new Catalog(items);
	}

	/** Asserts both the resolution status and the resolved item ({@code item} null = don't care). */
	static void assertResolution(NameResolver resolver, String signText, Resolution.Status status, String item) {
		Resolution actual = resolver.resolve(signText);
		String detail = " for sign text '" + signText + "' (got " + actual.status() + "/" + actual.item()
				+ (actual.candidates().isEmpty() ? "" : " candidates=" + actual.candidates()) + ")";
		assertEquals(status, actual.status(), "status" + detail);
		if (item != null) {
			assertEquals(item, actual.item(), "item" + detail);
		}
	}

	/**
	 * Where the real item catalog lives. Never bundled (D-06) — it is read from the
	 * sibling EMC Shopkeeper checkout, or from -Demcscribe.catalog=&lt;path&gt;.
	 */
	static Path realCatalogPath() {
		String override = System.getProperty("emcscribe.catalog");
		if (override != null && !override.isBlank()) {
			return Path.of(override);
		}
		return Path.of("..", "emc-shopkeeper-update", "src", "main", "resources", "emcshop", "items.xml");
	}
}
