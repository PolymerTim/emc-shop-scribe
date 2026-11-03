package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The scan's own file (D-47), and that scan records stay out of the inventory export. */
class ScanCsvTest {

	private static final Instant EARLIER = Instant.parse("2026-11-01T12:00:00Z");
	private static final Instant LATER = Instant.parse("2026-11-01T13:00:00Z");

	private static CaptureRecord scanned(Instant ts, int x, String price) {
		CaptureRecord.SignSnapshot sign = new CaptureRecord.SignSnapshot(new Position(x, 64, 30),
				"minecraft:oak_sign", null, List.of("Stranger", "64", price, "Pop Lvs"), null, List.of("", "", "", ""));

		return new AreaScan("scan").offer(new AreaScan.Observation(ts, "Me", "minecraft:town", "smp5", new TownGrid.Plot("smp5", 10, 0, 60, 60),
				new CaptureRecord.Residence("Stranger-1", "Stranger", 42)), sign, null).orElseThrow();
	}

	@Test
	@DisplayName("a scanned sign's row says what the sign says, and has no stock column at all")
	void row() {
		String csv = ScanCsv.render(ScanCsv.select(List.of(scanned(EARLIER, 65, "B 128")), null), ItemNames.NONE);
		String[] lines = csv.split("\n");

		assertEquals(String.join(",", ScanCsv.HEADERS), lines[0]);
		assertEquals("2026-11-01 12:00:00Z,smp5,Stranger-1,Stranger,42,65,64,30,Stranger,SHOP,Pop Lvs,,,,,,64,128,,2,,scan", lines[1]);
		assertTrue(ScanCsv.HEADERS.stream().noneMatch(header -> header.toLowerCase(Locale.ROOT).contains("quantity")));
	}

	@Test
	@DisplayName("each row names its item four ways, and a CHOOSE sign is a row with its price and no item (D-52)")
	void namesAndChoose() {
		GameNames game = GameNames.of(List.of("minecraft:red_poplar_leaves"),
				java.util.Map.of("block.minecraft.red_poplar_leaves", "Red Poplar Leaves"));
		CaptureRecord choose = new AreaScan("scan").offer(new AreaScan.Observation(EARLIER, "Me", "minecraft:town", "smp5",
				new TownGrid.Plot("smp5", 10, 0, 60, 60), null), new CaptureRecord.SignSnapshot(new Position(66, 64, 30),
				"minecraft:oak_sign", null, List.of("Stranger", "1", "B 500", "[CHOOSE]"), null, List.of("", "", "", "")), null)
				.orElseThrow();
		List<String> rows = ScanCsv.render(List.of(scanned(EARLIER, 65, "B 128"), choose),
				new ItemNames(game, null, new LearnedDictionary())).lines().toList();
		List<String> shop = ShopkeeperCsvTest.cells(rows.get(1));
		List<String> chooseRow = ShopkeeperCsvTest.cells(rows.get(2));

		assertEquals("Red Poplar Leaves", shop.get(ScanCsv.HEADERS.indexOf("Minecraft Name")));
		assertEquals("minecraft:red_poplar_leaves", shop.get(ScanCsv.HEADERS.indexOf("Minecraft ID")));
		assertEquals("INFERRED", shop.get(ScanCsv.HEADERS.indexOf("Resolution")));
		assertEquals("CHOOSE", chooseRow.get(ScanCsv.HEADERS.indexOf("Sign Kind")));
		assertEquals("[CHOOSE]", chooseRow.get(ScanCsv.HEADERS.indexOf("Sign Text")));
		assertEquals("", chooseRow.get(ScanCsv.HEADERS.indexOf("Minecraft Name")));
		assertEquals("", chooseRow.get(ScanCsv.HEADERS.indexOf("Resolution")));
		assertEquals("500", chooseRow.get(ScanCsv.HEADERS.indexOf("Buy Each")));
	}

	@Test
	@DisplayName("the price of one item is the sign's price over its lot, FREE is 0, and nothing is invented")
	void pricePerItem() {
		assertEquals("1.1574", ScanCsv.each(Price.of(2000), 1728));
		assertEquals("2", ScanCsv.each(Price.of(128), 64));
		assertEquals("0", ScanCsv.each(Price.FREE_PRICE, 1));
		assertEquals("", ScanCsv.each(null, 64));
		assertEquals("", ScanCsv.each(Price.of(5), null));
	}

	@Test
	@DisplayName("the same sign scanned twice is one row, the newest reading")
	void newestWins() {
		List<CaptureRecord> selected = ScanCsv.select(
				List.of(scanned(EARLIER, 65, "B 128"), scanned(LATER, 65, "B 256")), null);

		assertEquals(1, selected.size());
		assertEquals(LATER, selected.get(0).ts());
	}

	@Test
	@DisplayName("only what falls in the range covered is listed")
	void honoursTheRange() {
		List<CaptureRecord> selected = ScanCsv.select(
				List.of(scanned(EARLIER, 65, "B 128"), scanned(LATER, 66, "B 128")), LATER);

		assertEquals(1, selected.size());
		assertEquals(66, selected.get(0).sign().pos().x());
	}

	@Test
	@DisplayName("scan records never reach the Shopkeeper inventory, nor count as left out of it")
	void notInTheInventory() {
		ShopExport.Result result = ShopExport.build(List.of(scanned(EARLIER, 65, "B 128")),
				new ShopExport.Options(Set.of("me"), true, ExportScope.everything(), LATER), null);

		assertEquals(0, result.rows().size());
		assertEquals(0, result.unresolved().size());
		assertEquals(0, result.summary().foreign());
		assertEquals(0, result.summary().outOfScope());
	}

	@Test
	@DisplayName("a scan record survives the log's round trip with its null container and scan id")
	void survivesTheLog() {
		CaptureRecord record = scanned(EARLIER, 65, "B 128");

		assertEquals(record, CaptureRecordCodec.fromJsonLine(CaptureRecordCodec.toJsonLine(record)));
	}
}
