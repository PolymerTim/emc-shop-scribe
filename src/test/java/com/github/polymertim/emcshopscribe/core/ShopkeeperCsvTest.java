package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The file EMC Shopkeeper reads (docs/specs/capture-and-export.md §6.2). What is checked here is
 * shape and rules; that the header names are the ones Shopkeeper actually matches on is checked
 * against its source in {@link ShopkeeperContractTest}, because a remembered header list is exactly
 * the thing that goes stale.
 */
class ShopkeeperCsvTest {

	private static final Instant NOW = Instant.parse("2026-07-26T12:00:00Z");

	@Test
	@DisplayName("the header row leads with Shopkeeper's five columns")
	void headerRow() {
		List<String> header = cells(line(render(row("Stone", 20, 64, Price.of(8), null)), 0));

		assertEquals(List.of("Item", "Quantity", "Low Threshold", "Lot Size", "Price per Lot"),
				header.subList(0, 5));
		assertEquals(ShopkeeperCsv.HEADERS, header);
	}

	@Test
	@DisplayName("a row states the item, its stock and its price per lot")
	void oneRow() {
		List<String> cells = cells(line(render(row("Deepslate Lapis Lazuli Ore", 17, 64, Price.of(128), null)), 1));

		assertEquals("Deepslate Lapis Lazuli Ore", cells.get(0));
		assertEquals("17", cells.get(1));
		assertEquals("", cells.get(2), "the low-stock threshold is the owner's business, not the mod's");
		assertEquals("64", cells.get(3));
		assertEquals("128", cells.get(4));
	}

	/**
	 * A blank price means "keep what is stored" in Shopkeeper's importer, so a shop that went free
	 * has to say zero or it would silently keep charging yesterday's price.
	 */
	@Test
	@DisplayName("B FREE exports as 0, not as a blank price")
	void freeIsZero() {
		assertEquals("0", cells(line(render(row("Stone", 20, 64, Price.FREE_PRICE, null)), 1)).get(4));
	}

	@Test
	@DisplayName("a sell-only sign leaves the asking price blank rather than inventing one")
	void sellOnlyHasNoPrice() {
		List<String> cells = cells(line(render(row("Stone", 20, 64, null, Price.of(4))), 1));

		assertEquals("", cells.get(4), "no buy price on the sign means no asking price in the file");
		assertEquals("4", cells.get(5), "the sell price still goes in the column Shopkeeper ignores");
		assertEquals("64", cells.get(6));
	}

	@Test
	@DisplayName("the extra columns carry the evidence behind the row")
	void extraColumns() {
		ShopExport.Row row = new ShopExport.Row("Cobblestone", 12, 16, Price.of(4), null,
				Resolution.Status.CONFIRMED, true, false, NOW, List.of(new Position(12, -60, 0)));
		List<String> cells = cells(line(render(List.of(row)), 1));

		assertEquals("yes", cells.get(7), "hopper-fed and full means the stock is a lower bound");
		assertEquals("confirmed", cells.get(8));
		assertEquals("2026-07-26 12:00:00Z", cells.get(9));
		assertEquals("12,-60,0", cells.get(10));
	}

	@Test
	@DisplayName("a 0 that may be a name mismatch says so in the confidence column")
	void unmatchedStockIsVisible() {
		ShopExport.Row row = new ShopExport.Row("Lime Glass", 0, 64, Price.of(128), null,
				Resolution.Status.CONFIRMED, false, true, NOW, List.of(new Position(1, 2, 3)));

		assertTrue(cells(line(render(List.of(row)), 1)).get(8).contains("stock not matched"));
	}

	@Test
	@DisplayName("a cell holding a comma is quoted, so two containers do not become two columns")
	void commasAreQuoted() {
		ShopExport.Row row = new ShopExport.Row("Stone", 20, 64, Price.of(8), null, Resolution.Status.EXACT,
				false, false, NOW, List.of(new Position(1, 2, 3), new Position(4, 5, 6)));
		String line = line(render(List.of(row)), 1);

		assertTrue(line.contains("\"1,2,3; 4,5,6\""), line);
		assertEquals(ShopkeeperCsv.HEADERS.size(), cells(line).size());
	}

	@Test
	@DisplayName("an empty export is a header row and nothing else")
	void emptyExport() {
		String csv = render(List.of());

		assertEquals(1, csv.lines().count());
		assertEquals(ShopkeeperCsv.HEADERS, cells(csv.strip()));
	}

	// ---------------------------------------------------------------- helpers

	private static String render(List<ShopExport.Row> rows) {
		return ShopkeeperCsv.render(new ShopExport.Result(rows, List.of(),
				new ShopExport.Summary(rows.size(), rows.size(), rows.size(), 0, 0, 0, List.of())));
	}

	private static List<ShopExport.Row> row(String item, long quantity, Integer lot, Price buy, Price sell) {
		return List.of(new ShopExport.Row(item, quantity, lot, buy, sell, Resolution.Status.CONFIRMED,
				false, false, NOW, List.of(new Position(2, -60, 0))));
	}

	private static String line(String csv, int index) {
		return csv.lines().toList().get(index);
	}

	/** A CSV reader just good enough to check what we wrote — quoted cells, doubled quotes. */
	static List<String> cells(String line) {
		List<String> cells = new java.util.ArrayList<>();
		StringBuilder cell = new StringBuilder();
		boolean quoted = false;

		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);

			if (quoted) {
				if (c == '"') {
					if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
						cell.append('"');
						i++;
					} else {
						quoted = false;
					}
				} else {
					cell.append(c);
				}
			} else if (c == '"') {
				quoted = true;
			} else if (c == ',') {
				cells.add(cell.toString());
				cell.setLength(0);
			} else {
				cell.append(c);
			}
		}

		cells.add(cell.toString());
		return List.copyOf(cells);
	}
}
