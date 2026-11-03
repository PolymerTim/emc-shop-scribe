package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** The rules of an area scan (D-47): what may be read, and what gets written. */
class AreaScanTest {

	private static final Position PLAYER = new Position(69, 64, 30);
	private static final TownGrid.Plot PLOT = new TownGrid.Plot("smp5", 10, 0, 60, 60);

	private static final AreaScan.Observation HERE =
			new AreaScan.Observation(Instant.parse("2026-11-01T12:00:00Z"), "Me", "minecraft:town", "smp5", PLOT, null);

	private static CaptureRecord.SignSnapshot sign(Position pos, String... lines) {
		return new CaptureRecord.SignSnapshot(pos, "minecraft:oak_sign", null, List.of(lines), null,
				List.of("", "", "", ""));
	}

	private static CaptureRecord.SignSnapshot shop(Position pos, String owner) {
		return sign(pos, owner, "64", "B 128", "Cobblestone");
	}

	@Nested
	@DisplayName("How far it reaches: a 13x13x13 cube")
	class Reach {

		@Test
		@DisplayName("6 away on every axis at once is in reach, 10.4 blocks away at the corner")
		void cornerIsInReach() {
			assertTrue(AreaScan.inReach(PLAYER, new Position(63, 70, 36)));
			assertTrue(AreaScan.inReach(PLAYER, new Position(75, 58, 24)));
		}

		@Test
		@DisplayName("7 away on any one axis is not")
		void sevenIsNot() {
			assertFalse(AreaScan.inReach(PLAYER, new Position(62, 64, 30)));
			assertFalse(AreaScan.inReach(PLAYER, new Position(69, 71, 30)));
			assertFalse(AreaScan.inReach(PLAYER, new Position(69, 64, 37)));
		}
	}

	@Nested
	@DisplayName("Whose property it reads: only the plot underfoot")
	class Plot {

		@Test
		@DisplayName("a sign on this plot and within reach can be read")
		void onThisPlot() {
			assertTrue(AreaScan.readable(PLOT, PLAYER, new Position(65, 64, 30)));
		}

		@Test
		@DisplayName("a sign in the street or across it cannot, however close")
		void offThisPlot() {
			assertFalse(AreaScan.readable(PLOT, PLAYER, new Position(71, 64, 30)));
			assertFalse(AreaScan.readable(PLOT, PLAYER, new Position(74, 64, 30)));
		}

		@Test
		@DisplayName("nothing can be read with no plot underfoot, or from outside the plot named")
		void noPlot() {
			assertFalse(AreaScan.readable(null, PLAYER, new Position(65, 64, 30)));
			assertFalse(AreaScan.readable(PLOT, new Position(71, 64, 30), new Position(65, 64, 30)));
		}
	}

	@Nested
	@DisplayName("What it writes")
	class Records {

		private final AreaScan scan = new AreaScan("scan-1");

		@Test
		@DisplayName("a shop sign becomes a sign-only scan record")
		void shopSign() {
			Position pos = new Position(65, 64, 30);
			CaptureRecord record = scan.offer(HERE, shop(pos, "Me"), null).orElseThrow();

			assertEquals(CaptureRecord.Mode.SCAN, record.mode());
			assertNull(record.container(), "a scan opens nothing");
			assertEquals("scan-1", record.scanId());
			assertEquals(pos, record.sign().pos());
			assertEquals("smp5", record.server());
			assertEquals(1, scan.shopSigns());
		}

		@Test
		@DisplayName("another player's shop sign is recorded too: D-36 governs containers, not scans")
		void foreignSign() {
			CaptureRecord record = scan.offer(HERE, shop(new Position(65, 64, 30), "Stranger"), null).orElseThrow();

			assertEquals("Stranger", record.parse().owner());
		}

		@Test
		@DisplayName("standing still does not record a sign twice")
		void onceEach() {
			Position pos = new Position(65, 64, 30);

			assertTrue(scan.offer(HERE, shop(pos, "Me"), null).isPresent());
			assertTrue(scan.offer(HERE, shop(pos, "Me"), null).isEmpty());
			assertEquals(1, scan.shopSigns());
		}

		@Test
		@DisplayName("the same coordinates on another server are a different sign")
		void otherServer() {
			Position pos = new Position(65, 64, 30);
			AreaScan.Observation elsewhere = new AreaScan.Observation(HERE.ts(), "Me", "minecraft:town", "smp6", PLOT, null);

			assertTrue(scan.offer(HERE, shop(pos, "Me"), null).isPresent());
			assertTrue(scan.offer(elsewhere, shop(pos, "Me"), null).isPresent());
		}

		@Test
		@DisplayName("a sign that is not a shop is counted once and never written")
		void notAShop() {
			Position pos = new Position(66, 64, 30);

			assertTrue(scan.offer(HERE, sign(pos, "Welcome", "to", "my", "house"), null).isEmpty());
			assertTrue(scan.offer(HERE, sign(pos, "Welcome", "to", "my", "house"), null).isEmpty());
			assertEquals(0, scan.shopSigns());
			assertEquals(1, scan.otherSigns());
		}

		@Test
		@DisplayName("a CHOOSE sign is a shop and is recorded, with nothing to name (D-52)")
		void chooseSign() {
			CaptureRecord record = scan.offer(HERE, sign(new Position(65, 64, 30), "Stranger", "1", "B 500", "[CHOOSE]"),
					(text, contents) -> {
						throw new AssertionError("a CHOOSE sign names no item, so the resolver is not asked");
					}).orElseThrow();

			assertEquals(ParsedSign.Kind.CHOOSE, record.parse().kind());
			assertNull(record.resolve());
			assertEquals(1, scan.shopSigns());
		}

		@Test
		@DisplayName("a sign still being written is picked up once it reads as a shop")
		void signFinishedLater() {
			Position pos = new Position(66, 64, 30);

			assertTrue(scan.offer(HERE, sign(pos, "", "", "", ""), null).isEmpty());
			assertTrue(scan.offer(HERE, shop(pos, "Me"), null).isPresent());
			assertEquals(1, scan.shopSigns());
			assertEquals(0, scan.otherSigns());
		}

		@Test
		@DisplayName("the item is named from the sign alone, with no container contents to learn from")
		void resolvesWithoutContents() {
			scan.offer(HERE, shop(new Position(65, 64, 30), "Me"), (text, contents) -> {
				assertEquals("Cobblestone", text);
				assertTrue(contents.isEmpty());
				return null;
			}).orElseThrow();
		}
	}

	@Nested
	@DisplayName("Tags reach back (D-51)")
	class Backfill {

		private static final CaptureRecord.Residence RES = new CaptureRecord.Residence("Me-1", "Me", 5496);
		private static final TownGrid.Plot OTHER_PLOT = new TownGrid.Plot("smp5", 74, 0, 60, 60);

		private final AreaScan scan = new AreaScan("scan-1");

		@Test
		@DisplayName("a sign read before /res info is written again with the tag and its original time")
		void signReadEarlier() {
			CaptureRecord first = scan.offer(HERE, shop(new Position(65, 64, 30), "Me"), null).orElseThrow();
			assertTrue(scan.backfill(plot -> null).isEmpty(), "nothing known about the plot yet");

			List<CaptureRecord> tagged = scan.backfill(plot -> RES);

			assertEquals(1, tagged.size());
			assertEquals(RES, tagged.get(0).res());
			assertEquals(first.ts(), tagged.get(0).ts());
			assertEquals(first.sign(), tagged.get(0).sign());
			assertEquals(1, scan.shopSigns(), "still one sign");
			assertTrue(scan.backfill(plot -> RES).isEmpty(), "and only tagged once");
		}

		@Test
		@DisplayName("the export takes the tagged line, though both carry the same time")
		void exportTakesIt() {
			CaptureRecord first = scan.offer(HERE, shop(new Position(65, 64, 30), "Me"), null).orElseThrow();
			CaptureRecord tagged = scan.backfill(plot -> RES).get(0);

			assertEquals(List.of(tagged), ScanCsv.select(List.of(first, tagged), null));
		}

		@Test
		@DisplayName("a residence named on one plot tags only that plot's signs")
		void onlyThatPlot() {
			AreaScan.Observation there = new AreaScan.Observation(HERE.ts(), "Me", "minecraft:town", "smp5", OTHER_PLOT, null);
			scan.offer(HERE, shop(new Position(65, 64, 30), "Me"), null).orElseThrow();
			CaptureRecord neighbour = scan.offer(there, shop(new Position(75, 64, 30), "Stranger"), null).orElseThrow();

			List<CaptureRecord> tagged = scan.backfill(plot -> plot.equals(OTHER_PLOT) ? RES : null);

			assertEquals(1, tagged.size());
			assertEquals(neighbour.sign(), tagged.get(0).sign());
		}

		@Test
		@DisplayName("a sign read with its tag has nothing to wait for")
		void alreadyTagged() {
			AreaScan.Observation known = new AreaScan.Observation(HERE.ts(), "Me", "minecraft:town", "smp5", PLOT, RES);
			scan.offer(known, shop(new Position(65, 64, 30), "Me"), null).orElseThrow();

			assertTrue(scan.backfill(plot -> RES).isEmpty());
		}
	}
}
