package com.github.polymertim.emcshopscribe.core;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The whole capture history flattened into one spreadsheet row per record
 * (docs/specs/capture-and-export.md §6.1) — the analyst's view, and the file to send someone when
 * something looks wrong.
 *
 * <p>Unlike {@link ShopkeeperCsv} this aggregates nothing, filters nothing and hides nothing: every
 * record in the log gets a row, in the order it was captured, stale or not, resolved or not, whoever
 * owns the sign. That is the point — the export that makes decisions is next door, and this one is
 * how those decisions can be checked against what was actually seen.
 *
 * <p>Two sets of names, on purpose (D-52). The four "At Capture" columns are what the mod decided when
 * it read the sign, as the log stores it. The name columns beside the item text are worked out when the
 * file is written, the same way {@link ScanCsv} does, so they are the ones to read.
 */
public final class FullCsv {

	public static final List<String> HEADERS = List.of(
			"Captured At", "Mode", "Account", "Dimension", "Server",
			"Residence", "Residence Owner", "Residence Address",
			"Sign X", "Sign Y", "Sign Z", "Sign Block", "Sign Facing",
			"Sign Line 1", "Sign Line 2", "Sign Line 3", "Sign Line 4",
			"Sign Kind", "Sign Owner", "Lot Size", "Buy", "Sell", "Item Text",
			"Minecraft Name", "Minecraft ID", "Shopkeeper Name", "Resolution", "Candidates", "Parse Notes",
			"Resolution At Capture", "Item At Capture", "Candidates At Capture", "Resolve Note At Capture",
			"Container X", "Container Y", "Container Z", "Container Type", "Double Chest",
			"Slots", "Full", "Feeder", "Drain", "Contents",
			"Link Ambiguous", "Scan Id");

	private static final DateTimeFormatter TIMESTAMP =
			DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss'Z'").withZone(ZoneOffset.UTC);

	private FullCsv() {
	}

	public static String render(List<CaptureRecord> records, ItemNames names) {
		StringBuilder out = new StringBuilder();
		Csv.appendRow(out, HEADERS);

		for (CaptureRecord record : records) {
			Csv.appendRow(out, cells(record, names.of(record)));
		}

		return out.toString();
	}

	private static List<String> cells(CaptureRecord record, ItemNames.Names names) {
		List<String> cells = new ArrayList<>(HEADERS.size());
		ParsedSign parse = record.parse();
		Resolution resolve = record.resolve();
		CaptureRecord.SignSnapshot sign = record.sign();
		CaptureRecord.Residence res = record.res();
		CaptureRecord.ContainerSnapshot container = record.container();

		cells.add(record.ts() == null ? "" : TIMESTAMP.format(record.ts()));
		cells.add(record.mode() == null ? "" : record.mode().name().toLowerCase(Locale.ROOT));
		cells.add(text(record.account()));
		cells.add(text(record.dim()));
		cells.add(text(record.server()));

		cells.add(res == null ? "" : text(res.name()));
		cells.add(res == null ? "" : text(res.owner()));
		cells.add(res == null || res.address() == null ? "" : res.address().toString());

		cells.add(sign == null ? "" : Integer.toString(sign.pos().x()));
		cells.add(sign == null ? "" : Integer.toString(sign.pos().y()));
		cells.add(sign == null ? "" : Integer.toString(sign.pos().z()));
		cells.add(sign == null ? "" : text(sign.block()));
		cells.add(sign == null ? "" : text(sign.facing()));

		for (int line = 0; line < 4; line++) {
			cells.add(sign == null ? "" : line(sign.frontPlain(), line));
		}

		cells.add(parse == null || parse.kind() == null ? "" : parse.kind().name());
		cells.add(parse == null ? "" : text(parse.owner()));
		cells.add(parse == null || parse.lotQty() == null ? "" : parse.lotQty().toString());
		cells.add(parse == null ? "" : price(parse.buy()));
		cells.add(parse == null ? "" : price(parse.sell()));
		cells.add(parse == null ? "" : text(parse.itemText()));
		cells.addAll(ScanCsv.nameCells(names));
		cells.add(parse == null ? "" : String.join("; ", parse.notes()));

		cells.add(resolve == null || resolve.status() == null ? "" : resolve.status().name());
		cells.add(resolve == null ? "" : text(resolve.item()));
		cells.add(resolve == null ? "" : String.join("; ", resolve.candidates()));
		cells.add(resolve == null ? "" : text(resolve.note()));

		cells.add(container == null ? "" : Integer.toString(container.pos().x()));
		cells.add(container == null ? "" : Integer.toString(container.pos().y()));
		cells.add(container == null ? "" : Integer.toString(container.pos().z()));
		cells.add(container == null ? "" : text(container.type()));
		cells.add(container == null ? "" : yesNo(container.doubleChest()));
		cells.add(container == null ? "" : Integer.toString(container.slots()));
		cells.add(container == null ? "" : yesNo(container.full()));
		cells.add(container == null ? "" : yesNo(container.feeder()));
		cells.add(container == null ? "" : yesNo(container.drain()));
		cells.add(container == null ? "" : contents(container));

		cells.add(yesNo(record.linkAmbiguous()));
		cells.add(text(record.scanId()));

		return cells;
	}

	/** Reads as stock does on a shop sign: "17 × Deepslate Lapis Lazuli Ore". */
	private static String contents(CaptureRecord.ContainerSnapshot container) {
		List<String> stacks = new ArrayList<>(container.contents().size());

		for (CaptureRecord.ItemStack stack : container.contents()) {
			stacks.add(stack.count() + " × " + (stack.name() == null ? stack.id() : stack.name()));
		}

		return String.join("; ", stacks);
	}

	private static String line(List<String> lines, int index) {
		return lines == null || index >= lines.size() ? "" : text(lines.get(index));
	}

	private static String price(Price price) {
		if (price == null) {
			return "";
		}

		return price.free() ? "FREE" : Long.toString(price.amount());
	}

	private static String yesNo(boolean value) {
		return value ? "yes" : "no";
	}

	private static String text(String value) {
		return value == null ? "" : value;
	}
}
