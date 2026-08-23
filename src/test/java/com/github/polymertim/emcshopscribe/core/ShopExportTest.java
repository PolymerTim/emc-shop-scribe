package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The aggregation rules of docs/specs/capture-and-export.md §6 — the arithmetic between a history of
 * container-opens and one row per item. Every test here is a way the owner's stock number could come
 * out wrong.
 */
class ShopExportTest {

	private static final Instant NOW = Instant.parse("2026-07-26T12:00:00Z");
	private static final Position SIGN = new Position(2, -60, 1);
	private static final Position CHEST = new Position(2, -60, 0);

	private static final ShopExport.Options MINE =
			new ShopExport.Options(Set.of("FierendenMDS"), true, ExportScope.lastDays(30, NOW), NOW);

	@Test
	@DisplayName("one shop exports as one row: item, stock, price and lot")
	void oneShop() {
		ShopExport.Result result = build(List.of(
				shop(NOW, SIGN, CHEST, "Dpslt Lapis Ore", "Deepslate Lapis Lazuli Ore", 64, 128, 17)));

		assertEquals(1, result.rows().size());
		ShopExport.Row row = result.rows().get(0);
		assertEquals("Deepslate Lapis Lazuli Ore", row.item());
		assertEquals(17, row.quantity());
		assertEquals(64, row.lotSize());
		assertEquals(128, row.buy().amount());
		assertEquals(Resolution.Status.CONFIRMED, row.confidence());
		assertTrue(result.unresolved().isEmpty());
		assertEquals(1, result.summary().shops());
	}

	@Test
	@DisplayName("the latest capture of a shop wins — restocking does not add a second row")
	void latestCaptureWins() {
		ShopExport.Result result = build(List.of(
				shop(NOW.minus(Duration.ofHours(2)), SIGN, CHEST, "Cobblestone", "Cobblestone", 16, 4, 12),
				shop(NOW, SIGN, CHEST, "Cobblestone", "Cobblestone", 16, 4, 64)));

		assertEquals(1, result.rows().size());
		assertEquals(64, result.rows().get(0).quantity(), "the restocked count, not the sum of both visits");
	}

	@Test
	@DisplayName("two signs on one barrel are two shops, and neither counts the other's stock (D-19)")
	void twoSignsOneContainer() {
		Position barrel = new Position(20, -60, 0);
		CaptureRecord.ContainerSnapshot shared = container(barrel,
				List.of(stack("minecraft:stone", "Stone", 20), stack("minecraft:oak_planks", "Oak Planks", 30)));

		ShopExport.Result result = build(List.of(
				record(NOW, new Position(20, -60, 1), shared, "Stone", "Stone", 64, 8),
				record(NOW, new Position(20, -59, 0), shared, "Oak Planks", "Oak Planks", 64, 16)));

		assertEquals(2, result.rows().size());
		assertEquals(20, row(result, "Stone").quantity());
		assertEquals(30, row(result, "Oak Planks").quantity());
	}

	@Test
	@DisplayName("one item sold from two containers sums their stock")
	void twoContainersSum() {
		ShopExport.Result result = build(List.of(
				shop(NOW, SIGN, CHEST, "Cobblestone", "Cobblestone", 16, 4, 12),
				shop(NOW, new Position(30, -60, 1), new Position(30, -60, 0), "Cobblestone", "Cobblestone", 16, 4, 30)));

		assertEquals(1, result.rows().size());
		assertEquals(42, result.rows().get(0).quantity());
		assertEquals(2, result.rows().get(0).containers().size());
	}

	@Test
	@DisplayName("a capture with no server tag is the same shop, not a second one (D-18)")
	void untaggedCaptureIsNotASecondShop() {
		CaptureRecord untagged = shop(NOW.minus(Duration.ofHours(1)), SIGN, CHEST,
				"Dpslt Lapis Ore", "Deepslate Lapis Lazuli Ore", 64, 128, 17);
		CaptureRecord tagged = withServer(
				shop(NOW, SIGN, CHEST, "Dpslt Lapis Ore", "Deepslate Lapis Lazuli Ore", 64, 128, 17), "smp5");

		ShopExport.Result result = build(List.of(untagged, tagged));

		assertEquals(1, result.rows().size());
		assertEquals(17, result.rows().get(0).quantity(), "the same 17 items, counted once");
	}

	@Test
	@DisplayName("the same coordinates on two sub-servers stay two shops")
	void differentServersAreDifferentShops() {
		CaptureRecord smp5 = withServer(
				shop(NOW, SIGN, CHEST, "Cobblestone", "Cobblestone", 16, 4, 12), "smp5");
		CaptureRecord smp2 = withServer(
				shop(NOW, SIGN, CHEST, "Cobblestone", "Cobblestone", 16, 4, 30), "smp2");

		ShopExport.Result result = build(List.of(smp5, smp2));

		assertEquals(2, result.summary().shops());
		assertEquals(42, result.rows().get(0).quantity());
	}

	@Test
	@DisplayName("captures outside the export's scope are left out and counted")
	void outOfScopeCapturesAreCounted() {
		ShopExport.Result result = build(List.of(
				shop(NOW.minus(Duration.ofDays(45)), SIGN, CHEST, "Cobblestone", "Cobblestone", 16, 4, 12)));

		assertTrue(result.rows().isEmpty());
		assertEquals(1, result.summary().outOfScope());
	}

	@Test
	@DisplayName("another player's shop sign is not this player's inventory")
	void foreignSignsExcluded() {
		CaptureRecord foreign = withOwner(
				shop(NOW, SIGN, CHEST, "Cobblestone", "Cobblestone", 16, 4, 12), "SomebodyElse");

		ShopExport.Result result = build(List.of(foreign));

		assertTrue(result.rows().isEmpty());
		assertEquals(1, result.summary().foreign());
	}

	@Test
	@DisplayName("unresolved shops are left out of the CSV and listed for the owner to fix")
	void unresolvedGoesToTheSidecar() {
		CaptureRecord unknown = resolvedAs(
				shop(NOW, SIGN, CHEST, "Wibble Wobble", "Cobblestone", 16, 4, 12),
				Resolution.unresolved("no catalog name aligns with the sign text"));

		ShopExport.Result result = build(List.of(unknown));

		assertTrue(result.rows().isEmpty());
		assertEquals(1, result.unresolved().size());
		assertEquals("Wibble Wobble", result.unresolved().get(0).signText());
		assertTrue(result.unresolved().get(0).where().contains("2,-60,0"), result.unresolved().get(0).where());
	}

	@Test
	@DisplayName("inferred names are exported by default and excluded when the setting is off")
	void inferredFollowsTheSetting() {
		CaptureRecord inferred = resolvedAs(
				shop(NOW, SIGN, CHEST, "Cobblestn", "Cobblestone", 16, 4, 12),
				Resolution.inferred("Cobblestone", "word-alignment inference"));

		assertEquals(1, ShopExport.build(List.of(inferred), MINE, null).rows().size());

		ShopExport.Options off =
				new ShopExport.Options(Set.of("FierendenMDS"), false, ExportScope.lastDays(30, NOW), NOW);
		ShopExport.Result excluded = ShopExport.build(List.of(inferred), off, null);

		assertTrue(excluded.rows().isEmpty());
		assertEquals(1, excluded.unresolved().size());
		assertTrue(excluded.unresolved().get(0).reason().contains(Config.KEY_EXPORT_INCLUDE_INFERRED));
	}

	/**
	 * The case that makes the catalog part of the counting: EMC's catalog calls it "Lime Glass" and
	 * Minecraft calls the block in the barrel "Lime Stained Glass". Matching on the name alone finds
	 * nothing, and the row would export as 0 in stock — for exactly the items EMC abbreviates.
	 */
	@Test
	@DisplayName("stock is counted through the catalog's spelling, not only the container's")
	void countsThroughTheCatalogSpelling() {
		CaptureRecord record = resolvedAs(
				shop(NOW, SIGN, CHEST, "Lime Glass", "Lime Stained Glass", 64, 128, 40),
				Resolution.confirmed("Lime Glass"));

		UnaryOperator<String> catalog = name -> "Lime Stained Glass".equals(name) ? "Lime Glass" : name;

		assertEquals(0, ShopExport.build(List.of(record), MINE, null).rows().get(0).quantity(),
				"without a catalog the two names genuinely do not match");
		assertEquals(40, ShopExport.build(List.of(record), MINE, catalog).rows().get(0).quantity());
	}

	@Test
	@DisplayName("an item the container does not hold exports as 0 and says so")
	void unmatchedStockIsFlagged() {
		ShopExport.Result result = build(List.of(resolvedAs(
				shop(NOW, SIGN, CHEST, "Lime Glass", "Lime Stained Glass", 64, 128, 40),
				Resolution.confirmed("Lime Glass"))));

		ShopExport.Row row = result.rows().get(0);
		assertEquals(0, row.quantity());
		assertTrue(row.stockUnmatched());
		assertTrue(result.summary().warnings().stream().anyMatch(w -> w.contains("Lime Glass")),
				result.summary().warnings().toString());
	}

	@Test
	@DisplayName("a hopper-fed container that is full marks the row's stock as a lower bound")
	void feederAndFullIsALowerBound() {
		CaptureRecord record = shop(NOW, SIGN, CHEST, "Cobblestone", "Cobblestone", 16, 4, 12);
		CaptureRecord.ContainerSnapshot snapshot = record.container();
		CaptureRecord fed = with(record, new CaptureRecord.ContainerSnapshot(snapshot.pos(), snapshot.type(),
				false, snapshot.contents(), 1, true, true, false));

		assertTrue(build(List.of(fed)).rows().get(0).stockLowerBound());
	}

	@Test
	@DisplayName("two prices at the same lot size keep the newest and say so")
	void conflictingPricesWarn() {
		ShopExport.Result result = build(List.of(
				shop(NOW.minus(Duration.ofDays(1)), SIGN, CHEST, "Cobblestone", "Cobblestone", 16, 4, 12),
				shop(NOW, new Position(30, -60, 1), new Position(30, -60, 0), "Cobblestone", "Cobblestone", 16, 9, 30)));

		assertEquals(9, result.rows().get(0).buy().amount());
		assertTrue(result.summary().warnings().stream().anyMatch(w -> w.contains("more than one price")),
				result.summary().warnings().toString());
	}

	@Test
	@DisplayName("price tiers: the largest lot supplies the row, whichever sign was captured last (D-31)")
	void largestLotWinsThePriceTier() {
		Position barrel = new Position(20, -60, 0);
		CaptureRecord.ContainerSnapshot shared = container(barrel,
				List.of(stack("minecraft:diamond", "Diamond", 40)));

		// The tiers a real EMC shop advertises: one at a time, or sixteen at a discount. Both signs
		// sell out of the one barrel, so they are captured in the same container-open.
		CaptureRecord single = record(NOW, new Position(20, -60, 1), shared, "Diamond", "Diamond", 1, 10);
		CaptureRecord bulk = record(NOW, new Position(20, -59, 0), shared, "Diamond", "Diamond", 16, 120);

		// Bulk first, so the sign captured LAST is the single — under the old newest-wins rule this
		// row would carry 1 @ 10r, which is what makes this an assertion rather than a coincidence.
		ShopExport.Result result = build(List.of(bulk, single));

		assertEquals(1, result.rows().size());
		ShopExport.Row row = result.rows().get(0);
		assertEquals(16, row.lotSize(), "the row's lot is the bulk sign's");
		assertEquals(120, row.buy().amount(), "and its price is that lot's price, not the single's");
		assertEquals(40, row.quantity(), "one container is counted once however many signs point at it");
	}

	@Test
	@DisplayName("price tiers: capture order cannot change the row — the whole point of D-31")
	void priceTierIsNotDecidedByCaptureOrder() {
		Position barrel = new Position(20, -60, 0);
		CaptureRecord.ContainerSnapshot shared = container(barrel,
				List.of(stack("minecraft:diamond", "Diamond", 40)));

		CaptureRecord single = record(NOW, new Position(20, -60, 1), shared, "Diamond", "Diamond", 1, 10);
		CaptureRecord bulk = record(NOW, new Position(20, -59, 0), shared, "Diamond", "Diamond", 16, 120);

		// Same instant, opposite order in the log: exactly what happens when the two signs on one
		// barrel are read in whichever order the client walked them.
		ShopExport.Row first = build(List.of(single, bulk)).rows().get(0);
		ShopExport.Row second = build(List.of(bulk, single)).rows().get(0);

		assertEquals(first.lotSize(), second.lotSize());
		assertEquals(first.buy().amount(), second.buy().amount());
		assertEquals(16, second.lotSize());
	}

	@Test
	@DisplayName("price tiers: the warning names every tier, not only the one the file kept")
	void priceTierWarningNamesBothTiers() {
		Position barrel = new Position(20, -60, 0);
		CaptureRecord.ContainerSnapshot shared = container(barrel,
				List.of(stack("minecraft:diamond", "Diamond", 40)));

		ShopExport.Result result = build(List.of(
				record(NOW, new Position(20, -60, 1), shared, "Diamond", "Diamond", 1, 10),
				record(NOW, new Position(20, -59, 0), shared, "Diamond", "Diamond", 16, 120)));

		String warning = result.summary().warnings().stream()
				.filter(w -> w.contains("more than one price"))
				.findFirst()
				.orElseThrow(() -> new AssertionError("no price warning: " + result.summary().warnings()));

		assertTrue(warning.contains("120r per 16"), warning);
		assertTrue(warning.contains("10r"), "the tier that was NOT kept has to be nameable too: " + warning);
		assertTrue(warning.contains("largest lot"), "and the warning must say why that one won: " + warning);
	}

	@Test
	@DisplayName("price tiers: a sign with no stated lot cannot outrank one that has a lot")
	void unstatedLotDoesNotWin() {
		Position barrel = new Position(20, -60, 0);
		CaptureRecord.ContainerSnapshot shared = container(barrel,
				List.of(stack("minecraft:diamond", "Diamond", 40)));

		CaptureRecord bulk = record(NOW.minus(Duration.ofDays(1)), new Position(20, -59, 0), shared,
				"Diamond", "Diamond", 16, 120);
		CaptureRecord noLot = withLot(record(NOW, new Position(20, -60, 1), shared, "Diamond", "Diamond", 1, 10), null);

		ShopExport.Row row = build(List.of(bulk, noLot)).rows().get(0);

		assertEquals(16, row.lotSize(), "the newer capture states no lot, so it cannot supply the row's price");
		assertEquals(120, row.buy().amount());
	}

	@Test
	@DisplayName("rows come out in alphabetical order, whatever order they were captured in")
	void rowsAreSorted() {
		ShopExport.Result result = build(List.of(
				shop(NOW, SIGN, CHEST, "Stone", "Stone", 64, 8, 20),
				shop(NOW, new Position(30, -60, 1), new Position(30, -60, 0), "Cobblestone", "Cobblestone", 16, 4, 12)));

		assertEquals(List.of("Cobblestone", "Stone"), result.rows().stream().map(ShopExport.Row::item).toList());
	}

	@Test
	@DisplayName("a scan record has no container and never reaches the inventory export")
	void scanRecordsAreNotInventory() {
		CaptureRecord scan = new CaptureRecord(NOW, CaptureRecord.Mode.SCAN, "FierendenMDS",
				"minecraft:overworld", null, null, sign(SIGN), parse("Cobblestone", 16, 4),
				Resolution.exact("Cobblestone"), null, false, "scan-1");

		ShopExport.Result result = build(List.of(scan));

		assertTrue(result.rows().isEmpty());
		assertEquals(0, result.summary().shops());
	}

	// ---------------------------------------------------------------- fixtures

	private static ShopExport.Result build(List<CaptureRecord> records) {
		return ShopExport.build(records, MINE, null);
	}

	private static ShopExport.Row row(ShopExport.Result result, String item) {
		return result.rows().stream().filter(r -> r.item().equals(item)).findFirst().orElseThrow();
	}

	/** One captured shop: a sign selling {@code itemText}, a container holding {@code count} of it. */
	private static CaptureRecord shop(Instant ts, Position signPos, Position containerPos, String itemText,
			String stocked, int lotQty, long buy, int count) {
		CaptureRecord.ContainerSnapshot container = container(containerPos,
				List.of(stack("minecraft:" + stocked.toLowerCase().replace(' ', '_'), stocked, count)));

		return record(ts, signPos, container, itemText, stocked, lotQty, buy);
	}

	private static CaptureRecord record(Instant ts, Position signPos, CaptureRecord.ContainerSnapshot container,
			String itemText, String resolved, int lotQty, long buy) {
		return new CaptureRecord(ts, CaptureRecord.Mode.CONTAINER, "FierendenMDS", "minecraft:overworld", null,
				null, sign(signPos), parse(itemText, lotQty, buy), Resolution.confirmed(resolved), container,
				false, null);
	}

	private static CaptureRecord.ContainerSnapshot container(Position pos, List<CaptureRecord.ItemStack> contents) {
		return new CaptureRecord.ContainerSnapshot(pos, "minecraft:barrel", false, contents, 27, false, false, false);
	}

	private static CaptureRecord.ItemStack stack(String id, String name, int count) {
		return new CaptureRecord.ItemStack(id, name, count);
	}

	private static CaptureRecord.SignSnapshot sign(Position pos) {
		return new CaptureRecord.SignSnapshot(pos, "minecraft:oak_wall_sign", "south",
				List.of("FierendenMDS", "64", "B 128", "Item"), null, List.of("", "", "", ""));
	}

	private static ParsedSign parse(String itemText, int lotQty, long buy) {
		return new ParsedSign(ParsedSign.Kind.SHOP, "FierendenMDS", lotQty, Price.of(buy), null, itemText, List.of());
	}

	/** The same shop with a different (or absent) lot size on its sign. */
	private static CaptureRecord withLot(CaptureRecord record, Integer lotQty) {
		ParsedSign parse = record.parse();
		return new CaptureRecord(record.ts(), record.mode(), record.account(), record.dim(), record.server(),
				record.res(), record.sign(),
				new ParsedSign(parse.kind(), parse.owner(), lotQty, parse.buy(), parse.sell(), parse.itemText(),
						parse.notes()),
				record.resolve(), record.container(), record.linkAmbiguous(), record.scanId());
	}

	private static CaptureRecord withServer(CaptureRecord record, String server) {
		return new CaptureRecord(record.ts(), record.mode(), record.account(), record.dim(), server, record.res(),
				record.sign(), record.parse(), record.resolve(), record.container(), record.linkAmbiguous(),
				record.scanId());
	}

	private static CaptureRecord withOwner(CaptureRecord record, String owner) {
		ParsedSign parse = record.parse();
		return new CaptureRecord(record.ts(), record.mode(), record.account(), record.dim(), record.server(),
				record.res(), record.sign(),
				new ParsedSign(parse.kind(), owner, parse.lotQty(), parse.buy(), parse.sell(), parse.itemText(),
						parse.notes()),
				record.resolve(), record.container(), record.linkAmbiguous(), record.scanId());
	}

	private static CaptureRecord resolvedAs(CaptureRecord record, Resolution resolution) {
		return new CaptureRecord(record.ts(), record.mode(), record.account(), record.dim(), record.server(),
				record.res(), record.sign(), record.parse(), resolution, record.container(), record.linkAmbiguous(),
				record.scanId());
	}

	private static CaptureRecord with(CaptureRecord record, CaptureRecord.ContainerSnapshot container) {
		return new CaptureRecord(record.ts(), record.mode(), record.account(), record.dim(), record.server(),
				record.res(), record.sign(), record.parse(), record.resolve(), container, record.linkAmbiguous(),
				record.scanId());
	}
}
