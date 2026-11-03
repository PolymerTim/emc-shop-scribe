package com.github.polymertim.emcshopscribe.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What an area scan found: one row per shop sign, with no stock, because a scan opens nothing (D-47).
 *
 * <p><b>For players, and for programs players write (D-52).</b> Each row names its item four ways: the
 * sign's own text, Minecraft's name and id, and Shopkeeper's name when the player has its catalog. A
 * name that cannot be worked out is left blank rather than guessed. CHOOSE signs get a row too, with
 * their price and no item, because they are shops a price comparison should know about. The price per
 * item is the sign's price over its lot, with FREE as 0, so two shops can be compared directly.
 *
 * <p>Its own file on purpose. The Shopkeeper inventory CSV answers "what does my shop stock", and
 * these rows have no stock and may be other players' shops, so they never go there. When a sign was
 * scanned more than once in the range covered, the newest reading wins. An item the mod could not
 * name still gets a row, with the sign's own text and a blank {@code Item}: what the sign says is the
 * finding, and a scan has no container to learn the name from.
 */
public final class ScanCsv {

	public static final List<String> HEADERS = List.of(
			"Scanned At", "Server", "Residence", "Residence Owner", "Residence Address",
			"Sign X", "Sign Y", "Sign Z", "Shop Owner", "Sign Kind", "Sign Text",
			"Minecraft Name", "Minecraft ID", "Shopkeeper Name", "Resolution", "Candidates",
			"Lot Size", "Buy", "Sell", "Buy Each", "Sell Each", "Scan Id");

	private static final DateTimeFormatter TIMESTAMP =
			DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss'Z'").withZone(ZoneOffset.UTC);

	private record SignKey(String dim, String server, Position pos) {
	}

	private ScanCsv() {
	}

	/** {@return the newest reading of each scanned sign since {@code since}; null means the whole log} */
	public static List<CaptureRecord> select(List<CaptureRecord> records, Instant since) {
		Map<SignKey, CaptureRecord> newest = new LinkedHashMap<>();

		for (CaptureRecord record : records) {
			if (record.mode() != CaptureRecord.Mode.SCAN || record.sign() == null || record.parse() == null) {
				continue;
			}

			if (since != null && record.ts() != null && record.ts().isBefore(since)) {
				continue;
			}

			newest.merge(new SignKey(record.dim(), record.server(), record.sign().pos()), record,
					(old, latest) -> latest.ts() != null && old.ts() != null && latest.ts().isBefore(old.ts()) ? old : latest);
		}

		return List.copyOf(newest.values());
	}

	public static String render(List<CaptureRecord> selected, ItemNames names) {
		StringBuilder out = new StringBuilder();
		Csv.appendRow(out, HEADERS);

		for (CaptureRecord record : selected) {
			Csv.appendRow(out, cells(record, names.of(record)));
		}

		return out.toString();
	}

	private static List<String> cells(CaptureRecord record, ItemNames.Names names) {
		List<String> cells = new ArrayList<>(HEADERS.size());
		CaptureRecord.Residence res = record.res();
		Position pos = record.sign().pos();
		ParsedSign parse = record.parse();

		cells.add(record.ts() == null ? "" : TIMESTAMP.format(record.ts()));
		cells.add(record.server());
		cells.add(res == null ? "" : res.name());
		cells.add(res == null ? "" : res.owner());
		cells.add(res == null || res.address() == null ? "" : res.address().toString());
		cells.add(Integer.toString(pos.x()));
		cells.add(Integer.toString(pos.y()));
		cells.add(Integer.toString(pos.z()));
		cells.add(parse.owner());
		cells.add(parse.kind().name());
		cells.add(parse.itemText());
		cells.addAll(nameCells(names));
		cells.add(parse.lotQty() == null ? "" : parse.lotQty().toString());
		cells.add(price(parse.buy()));
		cells.add(price(parse.sell()));
		cells.add(each(parse.buy(), parse.lotQty()));
		cells.add(each(parse.sell(), parse.lotQty()));
		cells.add(record.scanId());
		return cells;
	}

	/** The five name cells, in {@link #HEADERS} order; {@link FullCsv} writes the same five. */
	static List<String> nameCells(ItemNames.Names names) {
		return List.of(
				names.minecraftName() == null ? "" : names.minecraftName(),
				names.minecraftId() == null ? "" : names.minecraftId(),
				names.shopkeeperName() == null ? "" : names.shopkeeperName(),
				names.status() == null ? "" : names.status().name(),
				String.join("; ", names.candidates()));
	}

	/** {@return the price of one item, to four places with trailing zeros dropped; FREE is 0} */
	static String each(Price price, Integer lot) {
		if (price == null || lot == null || lot <= 0) {
			return "";
		}

		return BigDecimal.valueOf(price.free() ? 0 : price.amount())
				.divide(BigDecimal.valueOf(lot), 4, RoundingMode.HALF_UP)
				.stripTrailingZeros()
				.toPlainString();
	}

	private static String price(Price price) {
		if (price == null) {
			return "";
		}

		return price.free() ? "FREE" : Long.toString(price.amount());
	}
}
