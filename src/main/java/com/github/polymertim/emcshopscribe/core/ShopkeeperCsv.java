package com.github.polymertim.emcshopscribe.core;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The EMC Shopkeeper inventory CSV — the round-trip goal (docs/specs/capture-and-export.md §6.2).
 * This file is read by another program, so this class is a <b>contract</b>, not a formatting
 * preference: the header names below are the ones Shopkeeper 3.9 matches on
 * ({@code emc-shopkeeper-update/docs/specs/inventory-import.md} §4, and its {@code InventoryCsv}
 * header-alias map, which {@code ShopkeeperContractTest} checks these names against rather than
 * trusting this comment).
 *
 * <p>Five columns are Shopkeeper's; the rest are ours. Shopkeeper matches columns by name and
 * <b>ignores the ones it does not know</b>, which is what lets one file be both a clean import and
 * a readable record of where each number came from.
 *
 * <p>Three rules that are easy to get subtly wrong:
 *
 * <ul>
 *   <li><b>{@code B FREE} exports as 0, not as blank.</b> In Shopkeeper a blank price means "keep
 *       whatever is already stored", so a shop that went free would silently keep yesterday's price.
 *       Zero is the number that says free.</li>
 *   <li><b>A sell-only shop has a blank price.</b> A sign that only buys from players states no
 *       asking price, and inventing one would put a fiction in the owner's price list. The sell side
 *       is still exported, in a column Shopkeeper ignores.</li>
 *   <li><b>Quantities are plain totals.</b> Shopkeeper accepts stack notation ({@code 4/10}) and
 *       adjustments ({@code +1/}) because people hand-edit these files; a generated file states the
 *       number it counted.</li>
 * </ul>
 */
public final class ShopkeeperCsv {

	/** Shopkeeper 3.9's own column names — the canonical spellings, not the accepted synonyms. */
	public static final String COLUMN_ITEM = "Item";
	public static final String COLUMN_QUANTITY = "Quantity";
	public static final String COLUMN_LOW_THRESHOLD = "Low Threshold";
	public static final String COLUMN_LOT_SIZE = "Lot Size";
	public static final String COLUMN_PRICE = "Price per Lot";

	/** Ours, ignored by Shopkeeper's importer: the evidence behind each row (§6.2). */
	public static final String COLUMN_SELL_PRICE = "Sell Price";
	public static final String COLUMN_SELL_PER = "Sell Per";
	public static final String COLUMN_STOCK_LOWER_BOUND = "Stock Lower Bound";
	public static final String COLUMN_CONFIDENCE = "Confidence";
	public static final String COLUMN_CAPTURED_AT = "Captured At";
	public static final String COLUMN_CONTAINER_POS = "Container Pos";

	public static final List<String> HEADERS = List.of(
			COLUMN_ITEM, COLUMN_QUANTITY, COLUMN_LOW_THRESHOLD, COLUMN_LOT_SIZE, COLUMN_PRICE,
			COLUMN_SELL_PRICE, COLUMN_SELL_PER, COLUMN_STOCK_LOWER_BOUND, COLUMN_CONFIDENCE,
			COLUMN_CAPTURED_AT, COLUMN_CONTAINER_POS);

	private static final DateTimeFormatter TIMESTAMP =
			DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss'Z'").withZone(ZoneOffset.UTC);

	private ShopkeeperCsv() {
	}

	/** {@return the file, header row first} Nothing else is written — a data file holds only data. */
	public static String render(ShopExport.Result result) {
		StringBuilder out = new StringBuilder();
		Csv.appendRow(out, HEADERS);

		for (ShopExport.Row row : result.rows()) {
			Csv.appendRow(out, cells(row));
		}

		return out.toString();
	}

	private static List<String> cells(ShopExport.Row row) {
		List<String> cells = new ArrayList<>(HEADERS.size());

		cells.add(row.item());
		cells.add(Long.toString(row.quantity()));
		cells.add("");                                          // Low Threshold — not the mod's business
		cells.add(lot(row.lotSize()));
		cells.add(price(row.buy()));
		cells.add(price(row.sell()));
		cells.add(row.sell() == null ? "" : lot(row.lotSize()));
		cells.add(row.stockLowerBound() ? "yes" : "");
		cells.add(confidence(row));
		cells.add(row.capturedAt() == null ? "" : TIMESTAMP.format(row.capturedAt()));
		cells.add(containers(row));

		return cells;
	}

	private static String lot(Integer lotSize) {
		return lotSize == null ? "" : Integer.toString(lotSize);
	}

	/** Free is a price of zero; absent is blank. See the class note — the two are not the same. */
	private static String price(Price price) {
		if (price == null) {
			return "";
		}

		return price.free() ? "0" : Long.toString(price.amount());
	}

	/**
	 * How the item name was arrived at, plus a flag when the stock count found nothing to count —
	 * the one case where a 0 in the Quantity column may mean "not matched" rather than "sold out".
	 */
	private static String confidence(ShopExport.Row row) {
		String status = row.confidence() == null ? "unknown" : row.confidence().name().toLowerCase(Locale.ROOT);
		return row.stockUnmatched() ? status + ", stock not matched" : status;
	}

	private static String containers(ShopExport.Row row) {
		List<String> positions = new ArrayList<>(row.containers().size());

		for (Position pos : row.containers()) {
			positions.add(pos.x() + "," + pos.y() + "," + pos.z());
		}

		return String.join("; ", positions);
	}
}
