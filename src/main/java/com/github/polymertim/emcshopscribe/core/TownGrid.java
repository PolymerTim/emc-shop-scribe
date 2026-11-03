package com.github.polymertim.emcshopscribe.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Where EMC's residences are, by arithmetic (D-47): every town is a regular grid of plots, so a
 * server's whole layout is a list of x offsets, a list of z offsets and a plot size.
 *
 * <p>This is what lets an area scan stop at the edge of the plot the player is standing on. The
 * radius alone cannot: streets are as narrow as 4 blocks, so 6 blocks reaches across them, and
 * {@code /res info} only ever names the residence underfoot, so a neighbour's sign would otherwise be
 * filed under the wrong address.
 *
 * <p><b>Geometry only:</b> no owners, no addresses, no names. Identity still comes from
 * {@code /res info}, live, so the data here cannot go stale when a residence changes hands. It ships
 * inside the mod so that the mod still never touches the network.
 *
 * <p>A position outside every cell has no plot, and the caller records nothing rather than guessing.
 * The grid is only true where a cell holds one residence that lives inside it. A cell touched by a
 * residence spanning a street (every smp town has a few, 124x124, mostly EMC's own attractions) or by
 * two residences at once is no plot at all (D-51), and a scan reads nothing there. A plot a block
 * larger or smaller than usual is still one player's plot, so it stays an ordinary cell.
 */
public final class TownGrid {

	/** The bundled data. Its note says where it came from. */
	public static final String RESOURCE = "/emcshopscribe/town-grids.json";

	/** The only dimension the grid describes: the same coordinates in the wild are not a plot. */
	public static final String TOWN_DIMENSION = "minecraft:town";

	/** One cell of a town's grid: {@code x}/{@code z} are its lowest corner. */
	public record Plot(String server, int x, int z, int width, int depth) {

		public boolean contains(int blockX, int blockZ) {
			return blockX >= x && blockX < x + width && blockZ >= z && blockZ < z + depth;
		}
	}

	private record Town(int width, int depth, List<Integer> xs, List<Integer> zs, List<OddArea> oddAreas) {
	}

	private record OddArea(int x, int z, int width, int depth) {

		boolean touches(int cellX, int cellZ, int cellWidth, int cellDepth) {
			return x < cellX + cellWidth && cellX < x + width && z < cellZ + cellDepth && cellZ < z + depth;
		}
	}

	private final Map<String, Town> towns;

	private TownGrid(Map<String, Town> towns) {
		this.towns = towns;
	}

	/** {@return the grid shipped in the jar, or an empty one when it cannot be read, which finds no plots} */
	public static TownGrid bundled() {
		try (InputStream in = TownGrid.class.getResourceAsStream(RESOURCE)) {
			return in == null ? parse("{}") : parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
		} catch (IOException | RuntimeException e) {
			return parse("{}");
		}
	}

	@SuppressWarnings("unchecked")
	static TownGrid parse(String json) {
		Map<String, Town> towns = new HashMap<>();
		Object servers = Json.parseObject(json).get("servers");

		if (servers instanceof Map<?, ?> map) {
			for (Map.Entry<?, ?> entry : map.entrySet()) {
				Map<String, Object> town = (Map<String, Object>) entry.getValue();
				Map<String, Object> plot = (Map<String, Object>) town.get("plot");

				towns.put(entry.getKey().toString().toLowerCase(Locale.ROOT), new Town(
						((Number) plot.get("w")).intValue(),
						((Number) plot.get("h")).intValue(),
						offsets(town.get("xs")),
						offsets(town.get("zs")),
						oddAreas(town.get("oddAreas"))));
			}
		}

		return new TownGrid(towns);
	}

	private static List<Integer> offsets(Object value) {
		List<Integer> offsets = new ArrayList<>();

		for (Object offset : (List<?>) value) {
			offsets.add(((Number) offset).intValue());
		}

		return offsets;
	}

	private static List<OddArea> oddAreas(Object value) {
		List<OddArea> areas = new ArrayList<>();

		if (value instanceof List<?> list) {
			for (Object area : list) {
				List<Integer> xzwh = offsets(area);
				areas.add(new OddArea(xzwh.get(0), xzwh.get(1), xzwh.get(2), xzwh.get(3)));
			}
		}

		return areas;
	}

	/**
	 * {@return the plot holding this block column, or empty on a street, outside the town, in a cell an
	 * odd-sized area touches, or on a server the grid does not know}
	 *
	 * @param server the sub-server tag ({@link ServerTag}); null means unknown, which finds nothing
	 */
	public Optional<Plot> plotAt(String server, int x, int z) {
		Town town = server == null ? null : towns.get(server.toLowerCase(Locale.ROOT));

		if (town == null) {
			return Optional.empty();
		}

		Optional<Integer> cellX = cellStart(town.xs(), town.width(), x);
		Optional<Integer> cellZ = cellStart(town.zs(), town.depth(), z);

		if (cellX.isEmpty() || cellZ.isEmpty()
				|| town.oddAreas().stream().anyMatch(odd -> odd.touches(cellX.get(), cellZ.get(), town.width(), town.depth()))) {
			return Optional.empty();
		}

		return Optional.of(new Plot(server.toLowerCase(Locale.ROOT), cellX.get(), cellZ.get(), town.width(), town.depth()));
	}

	private static Optional<Integer> cellStart(List<Integer> starts, int size, int value) {
		for (int start : starts) {
			if (value >= start && value < start + size) {
				return Optional.of(start);
			}
		}

		return Optional.empty();
	}
}
