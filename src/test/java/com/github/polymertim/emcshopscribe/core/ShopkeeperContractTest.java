package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The one contract this project shares with its sibling: EMC Shopkeeper's inventory CSV. This test
 * reads <b>Shopkeeper's own source</b> — the header-alias map in {@code InventoryCsv} and the price
 * pattern in {@code ShopPrice} — and checks what we write against it, rather than against a header
 * list remembered in a spec. The whole point is that a rename over there fails a build over here
 * instead of producing a file that imports into the wrong columns.
 *
 * <p>The sibling checkout is at {@code ../emc-shopkeeper-update} (override with
 * {@code -Demcscribe.shopkeeper=<repo root>}). Absent ⇒ this class skips, exactly as
 * {@code RealCatalogTest} does with {@code items.xml}: the two projects coordinate, they do not
 * couple, and neither may become unbuildable without the other.
 */
class ShopkeeperContractTest {

	/** {@code headerAliases.put("lot size", COLUMN_LOT_SIZE)} — the spelling → column mapping. */
	private static final Pattern ALIAS =
			Pattern.compile("headerAliases\\.put\\(\"([^\"]+)\"\\s*,\\s*(COLUMN_\\w+)\\)");

	/** {@code public static final String COLUMN_LOT_SIZE = "Lot Size";} */
	private static final Pattern CONSTANT =
			Pattern.compile("(COLUMN_\\w+)\\s*=\\s*\"([^\"]+)\"");

	private static Map<String, String> aliases;
	private static Map<String, String> constants;
	private static Pattern shopPrice;

	@BeforeAll
	static void readShopkeeperSource() throws IOException {
		Path root = shopkeeperRepo();
		Path inventoryCsv = root.resolve(Path.of("src", "main", "java", "emcshop", "InventoryCsv.java"));
		Path shopPriceSource = root.resolve(Path.of("src", "main", "java", "emcshop", "util", "ShopPrice.java"));

		assumeTrue(Files.isReadable(inventoryCsv) && Files.isReadable(shopPriceSource),
				"EMC Shopkeeper's source was not found at " + root.toAbsolutePath()
						+ " — skipping the CSV contract checks (set -Demcscribe.shopkeeper=<repo root>)");

		String source = Files.readString(inventoryCsv, StandardCharsets.UTF_8);
		constants = matches(CONSTANT, source);
		aliases = matches(ALIAS, source);

		assertTrue(constants.size() >= 5, "could not read the column constants out of " + inventoryCsv);
		assertTrue(aliases.size() >= 10, "could not read the header aliases out of " + inventoryCsv);

		shopPrice = pricePattern(Files.readString(shopPriceSource, StandardCharsets.UTF_8));
	}

	@Test
	@DisplayName("our five column names are the ones Shopkeeper calls canonical")
	void canonicalNamesMatch() {
		assertEquals(constants.get("COLUMN_ITEM"), ShopkeeperCsv.COLUMN_ITEM);
		assertEquals(constants.get("COLUMN_QUANTITY"), ShopkeeperCsv.COLUMN_QUANTITY);
		assertEquals(constants.get("COLUMN_LOW_THRESHOLD"), ShopkeeperCsv.COLUMN_LOW_THRESHOLD);
		assertEquals(constants.get("COLUMN_LOT_SIZE"), ShopkeeperCsv.COLUMN_LOT_SIZE);
		assertEquals(constants.get("COLUMN_PRICE"), ShopkeeperCsv.COLUMN_PRICE);
	}

	@Test
	@DisplayName("Shopkeeper's importer maps each of our headers to the column we meant")
	void headersLandInTheRightColumns() {
		assertEquals("COLUMN_ITEM", column(ShopkeeperCsv.COLUMN_ITEM));
		assertEquals("COLUMN_QUANTITY", column(ShopkeeperCsv.COLUMN_QUANTITY));
		assertEquals("COLUMN_LOW_THRESHOLD", column(ShopkeeperCsv.COLUMN_LOW_THRESHOLD));
		assertEquals("COLUMN_LOT_SIZE", column(ShopkeeperCsv.COLUMN_LOT_SIZE));
		assertEquals("COLUMN_PRICE", column(ShopkeeperCsv.COLUMN_PRICE));
	}

	/**
	 * The real risk in adding columns of our own: not that they are ignored, but that one of them is
	 * <i>not</i> — "Price" and "Per" are both accepted spellings over there, so a casually named
	 * extra column could quietly take over a real one.
	 */
	@Test
	@DisplayName("our extra columns are ones Shopkeeper ignores, not ones it recognises")
	void extraColumnsAreIgnored() {
		for (String header : List.of(ShopkeeperCsv.COLUMN_SELL_PRICE, ShopkeeperCsv.COLUMN_SELL_PER,
				ShopkeeperCsv.COLUMN_STOCK_LOWER_BOUND, ShopkeeperCsv.COLUMN_CONFIDENCE,
				ShopkeeperCsv.COLUMN_CAPTURED_AT, ShopkeeperCsv.COLUMN_CONTAINER_POS)) {
			assertNull(column(header), "'" + header + "' is a column Shopkeeper reads — pick another name");
		}
	}

	@Test
	@DisplayName("the file has the two columns Shopkeeper refuses to import without")
	void requiredColumnsArePresent() {
		assertTrue(ShopkeeperCsv.HEADERS.contains(ShopkeeperCsv.COLUMN_ITEM));
		assertTrue(ShopkeeperCsv.HEADERS.contains(ShopkeeperCsv.COLUMN_QUANTITY));
	}

	@Test
	@DisplayName("every price we write parses under Shopkeeper's own price pattern")
	void pricesParse() {
		List<ShopExport.Row> rows = List.of(
				row("Deepslate Lapis Lazuli Ore", 17, 64, Price.of(10_000), Price.of(1_000)),
				row("Stone", 20, 1, Price.of(128), null),
				row("Free Samples", 3, 16, Price.FREE_PRICE, null),
				row("Buy Only", 0, 64, null, Price.of(4)));

		List<String> lines = ShopkeeperCsv.render(new ShopExport.Result(rows, List.of(),
				new ShopExport.Summary(4, 4, 4, 0, 0, 0, List.of()))).lines().toList();

		int price = ShopkeeperCsv.HEADERS.indexOf(ShopkeeperCsv.COLUMN_PRICE);
		int lot = ShopkeeperCsv.HEADERS.indexOf(ShopkeeperCsv.COLUMN_LOT_SIZE);
		int quantity = ShopkeeperCsv.HEADERS.indexOf(ShopkeeperCsv.COLUMN_QUANTITY);
		int sell = ShopkeeperCsv.HEADERS.indexOf(ShopkeeperCsv.COLUMN_SELL_PRICE);

		for (String line : lines.subList(1, lines.size())) {
			List<String> cells = ShopkeeperCsvTest.cells(line);

			assertPrice(cells.get(price), line);
			assertPrice(cells.get(sell), line);
			assertTrue(cells.get(quantity).matches("\\d+"), "quantity should be a plain total: " + line);

			if (!cells.get(lot).isEmpty()) {
				assertTrue(cells.get(lot).matches("\\d+"), "lot size should be a plain number: " + line);
			}
		}
	}

	private static void assertPrice(String cell, String line) {
		if (!cell.isEmpty()) {
			assertTrue(shopPrice.matcher(cell).matches(),
					"'" + cell + "' is not a price Shopkeeper can parse: " + line);
		}
	}

	// ---------------------------------------------------------------- reading the sibling source

	private static Path shopkeeperRepo() {
		String override = System.getProperty("emcscribe.shopkeeper");

		return override == null || override.isBlank()
				? Path.of("..", "emc-shopkeeper-update")
				: Path.of(override);
	}

	/** {@return the constant name our header lands in, or null when Shopkeeper ignores it} */
	private static String column(String header) {
		return aliases.get(header.toLowerCase(Locale.ROOT));
	}

	private static Map<String, String> matches(Pattern pattern, String source) {
		Map<String, String> found = new HashMap<>();
		Matcher matcher = pattern.matcher(source);

		while (matcher.find()) {
			found.putIfAbsent(matcher.group(1), matcher.group(2));
		}

		return found;
	}

	/**
	 * Lifts the price pattern out of {@code ShopPrice} — it is a Java string literal in the source,
	 * so every doubled backslash becomes one before it can be compiled here.
	 */
	private static Pattern pricePattern(String source) {
		Matcher matcher = Pattern.compile("Pattern\\.compile\\(\"(.*?)\"\\s*,").matcher(source);

		assertTrue(matcher.find(), "could not find the price pattern in ShopPrice.java");
		String literal = matcher.group(1).replace("\\\\", "\\");
		Pattern pattern = Pattern.compile(literal, Pattern.CASE_INSENSITIVE);

		assertNotNull(pattern);
		return pattern;
	}

	private static ShopExport.Row row(String item, long quantity, Integer lot, Price buy, Price sell) {
		return new ShopExport.Row(item, quantity, lot, buy, sell, Resolution.Status.CONFIRMED, false, false,
				Instant.parse("2026-07-26T12:00:00Z"), List.of(new Position(1, 2, 3)));
	}
}
