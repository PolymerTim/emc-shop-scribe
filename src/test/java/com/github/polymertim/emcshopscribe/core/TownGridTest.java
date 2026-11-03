package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Which plot a block column is in (D-47), against the data the mod actually ships. */
class TownGridTest {

	private final TownGrid grid = TownGrid.bundled();

	@Test
	@DisplayName("utopia plots are 120 wide, and two points 8 blocks apart inside one are on the same plot")
	void utopiaPlot() {
		var plot = grid.plotAt("utopia", 1317, 1266);

		assertTrue(plot.isPresent());
		assertEquals(120, plot.get().width());
		assertEquals(plot, grid.plotAt("utopia", 1309, 1262));
	}

	@Test
	@DisplayName("a street between two plots is on neither, and each side is its own plot")
	void streetIsNoPlot() {
		// smp5's x offsets run ..., 10, 74, ... with 60-wide plots, so x 70 to 73 is a 4-wide street.
		var west = grid.plotAt("smp5", 69, 30);
		var east = grid.plotAt("smp5", 74, 30);

		assertTrue(west.isPresent());
		assertTrue(east.isPresent());
		assertNotEquals(west, east);

		for (int x = 70; x <= 73; x++) {
			assertTrue(grid.plotAt("smp5", x, 30).isEmpty(), "x=" + x);
		}
	}

	@Test
	@DisplayName("outside the town, or on a server nobody knows, there is no plot rather than a guess")
	void unknownPlaces() {
		assertTrue(grid.plotAt("smp5", 1_000_000, 30).isEmpty());
		assertTrue(grid.plotAt("smp99", 69, 30).isEmpty());
		assertTrue(grid.plotAt(null, 69, 30).isEmpty());
	}

	@Test
	@DisplayName("a cell an odd-sized area touches is no plot, and its neighbours are unaffected (D-51)")
	void oddSizedAreas() {
		TownGrid withOdd = TownGrid.parse("""
				{"servers": {"smp1": {"plot": {"w": 60, "h": 60}, "xs": [0, 64, 128], "zs": [0],
				"oddAreas": [[70, 10, 5, 5]]}}}""");

		assertTrue(withOdd.plotAt("smp1", 72, 12).isEmpty(), "inside the odd area");
		assertTrue(withOdd.plotAt("smp1", 120, 50).isEmpty(), "elsewhere in the cell it touches");
		assertTrue(withOdd.plotAt("smp1", 30, 30).isPresent(), "the next cell along");
		assertTrue(withOdd.plotAt("smp1", 130, 30).isPresent(), "and the one after");
	}

	@Test
	@DisplayName("an area spanning a street rules out the cell on each side")
	void oddAreaAcrossAStreet() {
		TownGrid withOdd = TownGrid.parse("""
				{"servers": {"smp1": {"plot": {"w": 60, "h": 60}, "xs": [0, 64], "zs": [0],
				"oddAreas": [[50, 0, 20, 20]]}}}""");

		assertTrue(withOdd.plotAt("smp1", 10, 40).isEmpty());
		assertTrue(withOdd.plotAt("smp1", 100, 40).isEmpty());
	}

	@Test
	@DisplayName("in the shipped data, a residence spanning a street is no plot, on any of its four cells")
	void attractionIsNoPlot() {
		// smp4's 124x124 area at x 74, z -201, which covers two cells each way and the street between.
		assertTrue(grid.plotAt("smp4", 80, -190).isEmpty());
		assertTrue(grid.plotAt("smp4", 190, -80).isEmpty());
		assertTrue(grid.plotAt("smp4", 80, -250).isPresent(), "the next plot north is unaffected");
	}

	@Test
	@DisplayName("in the shipped data, a plot one block narrower than usual is still a plot")
	void offByOnePlotIsAPlot() {
		// smp9's 59x60 residence at x 549, z 1434.
		assertTrue(grid.plotAt("smp9", 560, 1450).isPresent());
	}

	@Test
	@DisplayName("in the shipped data, one residence off the grid adds no false strip of street to a plot row")
	void noStrayLines() {
		// Each of these was a plot in the first derivation, on every row or column of its town.
		assertTrue(grid.plotAt("smp3", 30, 1423).isEmpty(), "smp3's stray z 1366");
		assertTrue(grid.plotAt("smp5", -813, 30).isEmpty(), "smp5's stray x -813");
	}

	@Test
	@DisplayName("in the shipped data, no two cells overlap on any server, and every town has its grid")
	@SuppressWarnings("unchecked")
	void cellsNeverOverlap() throws Exception {
		try (var in = TownGrid.class.getResourceAsStream(TownGrid.RESOURCE)) {
			Map<String, Object> servers = (Map<String, Object>) Json.parseObject(
					new String(in.readAllBytes(), StandardCharsets.UTF_8)).get("servers");

			assertEquals(10, servers.size());

			for (Map.Entry<String, Object> server : servers.entrySet()) {
				Map<String, Object> town = (Map<String, Object>) server.getValue();
				Map<String, Object> plot = (Map<String, Object>) town.get("plot");
				assertLinesApart(server.getKey(), (List<Number>) town.get("xs"), ((Number) plot.get("w")).intValue());
				assertLinesApart(server.getKey(), (List<Number>) town.get("zs"), ((Number) plot.get("h")).intValue());
			}
		}
	}

	private static void assertLinesApart(String server, List<Number> lines, int size) {
		for (int i = 1; i < lines.size(); i++) {
			assertTrue(lines.get(i).intValue() >= lines.get(i - 1).intValue() + size, server + " at " + lines.get(i));
		}
	}

	@Test
	@DisplayName("an unreadable grid finds no plots, so a scan records nothing")
	void emptyGrid() {
		assertTrue(TownGrid.parse("{}").plotAt("smp5", 69, 30).isEmpty());
	}
}
