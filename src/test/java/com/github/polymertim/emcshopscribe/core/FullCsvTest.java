package com.github.polymertim.emcshopscribe.core;

import static com.github.polymertim.emcshopscribe.core.ShopkeeperCsvTest.cells;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The analyst's export (docs/specs/capture-and-export.md §6.1): every record, nothing decided. */
class FullCsvTest {

	@Test
	@DisplayName("one row per record, in capture order, with every column filled")
	void oneRowPerRecord() {
		String csv = FullCsv.render(List.of(record(), scanRecord()), ItemNames.NONE);
		List<String> lines = csv.lines().toList();

		assertEquals(3, lines.size());
		assertEquals(FullCsv.HEADERS, cells(lines.get(0)));

		List<String> row = cells(lines.get(1));
		assertEquals(FullCsv.HEADERS.size(), row.size());
		assertEquals("2026-07-26 12:00:00Z", row.get(FullCsv.HEADERS.indexOf("Captured At")));
		assertEquals("smp5", row.get(FullCsv.HEADERS.indexOf("Server")));
		assertEquals("FierendenMDS-2", row.get(FullCsv.HEADERS.indexOf("Residence")));
		assertEquals("B 10K : 1K S", row.get(FullCsv.HEADERS.indexOf("Sign Line 3")));
		assertEquals("10000", row.get(FullCsv.HEADERS.indexOf("Buy")));
		assertEquals("Deepslate Lapis Lazuli Ore", row.get(FullCsv.HEADERS.indexOf("Item At Capture")));
		assertEquals("17 × Deepslate Lapis Lazuli Ore", row.get(FullCsv.HEADERS.indexOf("Contents")));
		assertEquals("yes", row.get(FullCsv.HEADERS.indexOf("Feeder")));
	}

	/**
	 * Nothing is filtered: a scan record has no container, another player's sign is still a record,
	 * and an unresolved one is the very row somebody would be looking for.
	 */
	@Test
	@DisplayName("a record with no container leaves those columns empty rather than being dropped")
	void scanRecordsSurvive() {
		List<String> row = cells(FullCsv.render(List.of(scanRecord()), ItemNames.NONE).lines().toList().get(1));

		assertEquals("scan", row.get(FullCsv.HEADERS.indexOf("Mode")));
		assertEquals("", row.get(FullCsv.HEADERS.indexOf("Container X")));
		assertEquals("", row.get(FullCsv.HEADERS.indexOf("Slots")));
		assertEquals("scan-1", row.get(FullCsv.HEADERS.indexOf("Scan Id")));
	}

	@Test
	@DisplayName("a parse note holding a comma stays one cell")
	void commasStayInsideTheirCell() {
		String line = FullCsv.render(List.of(record()), ItemNames.NONE).lines().toList().get(1);
		List<String> row = cells(line);

		assertTrue(line.contains("\"linked to the container below the sign; EMC's priority rule"), line);
		assertEquals(FullCsv.HEADERS.size(), row.size());
		assertTrue(row.get(FullCsv.HEADERS.indexOf("Parse Notes")).contains("and the one above the sign"), line);
	}

	@Test
	@DisplayName("the name columns are worked out when the file is written, from the container where it proved the item")
	void namesFromTheContainer() {
		GameNames game = GameNames.of(List.of("minecraft:deepslate_lapis_ore"),
				java.util.Map.of("block.minecraft.deepslate_lapis_ore", "Deepslate Lapis Lazuli Ore"));
		List<String> row = cells(FullCsv.render(List.of(record()), new ItemNames(game, null, new LearnedDictionary()))
				.lines().toList().get(1));

		assertEquals("Deepslate Lapis Lazuli Ore", row.get(FullCsv.HEADERS.indexOf("Minecraft Name")));
		assertEquals("minecraft:deepslate_lapis_ore", row.get(FullCsv.HEADERS.indexOf("Minecraft ID")));
		assertEquals("CONFIRMED", row.get(FullCsv.HEADERS.indexOf("Resolution")));
		assertEquals("", row.get(FullCsv.HEADERS.indexOf("Shopkeeper Name")));
	}

	private static CaptureRecord record() {
		return new CaptureRecord(Instant.parse("2026-07-26T12:00:00Z"), CaptureRecord.Mode.CONTAINER,
				"FierendenMDS", "minecraft:overworld", "smp5",
				new CaptureRecord.Residence("FierendenMDS-2", "FierendenMDS", 5496),
				new CaptureRecord.SignSnapshot(new Position(2, -60, 1), "minecraft:oak_wall_sign", "south",
						List.of("FierendenMDS", "64", "B 10K : 1K S", "Dpslt Lapis Ore"), null,
						List.of("", "", "", "")),
				new ParsedSign(ParsedSign.Kind.SHOP, "FierendenMDS", 64, Price.of(10_000), Price.of(1_000),
						"Dpslt Lapis Ore",
						List.of("linked to the container below the sign",
								"EMC's priority rule picked it over the container the sign hangs on, "
										+ "and the one above the sign")),
				Resolution.confirmed("Deepslate Lapis Lazuli Ore"),
				new CaptureRecord.ContainerSnapshot(new Position(2, -60, 0), "minecraft:chest", false,
						List.of(new CaptureRecord.ItemStack("minecraft:deepslate_lapis_ore",
								"Deepslate Lapis Lazuli Ore", 17)),
						27, false, true, false),
				false, null);
	}

	private static CaptureRecord scanRecord() {
		return new CaptureRecord(Instant.parse("2026-07-26T12:05:00Z"), CaptureRecord.Mode.SCAN, "FierendenMDS",
				"minecraft:overworld", null, null,
				new CaptureRecord.SignSnapshot(new Position(9, -60, 1), "minecraft:oak_sign", "north",
						List.of("Somebody", "1", "B FREE", "Stone"), null, List.of("", "", "", "")),
				new ParsedSign(ParsedSign.Kind.SHOP, "Somebody", 1, Price.FREE_PRICE, null, "Stone", List.of()),
				Resolution.exact("Stone"), null, false, "scan-1");
	}
}
