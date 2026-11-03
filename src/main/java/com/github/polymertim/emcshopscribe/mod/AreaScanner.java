package com.github.polymertim.emcshopscribe.mod;

import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

import com.github.polymertim.emcshopscribe.core.AreaScan;
import com.github.polymertim.emcshopscribe.core.CaptureRecord;
import com.github.polymertim.emcshopscribe.core.Config;
import com.github.polymertim.emcshopscribe.core.ContainerCapture;
import com.github.polymertim.emcshopscribe.core.Position;
import com.github.polymertim.emcshopscribe.core.TownGrid;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * Mode 2 (D-47): {@code /scribe scan on}, then walk around. Twice a second this looks at the block
 * entities the client already holds near the player and records the shop signs it finds.
 *
 * <p><b>Passive, like everything else here (D-07):</b> it reads what the server has already sent and
 * writes a local file. It sends nothing, moves nothing and opens nothing.
 *
 * <p>The state is in memory only, so a scan is off at every launch for the reason recording is
 * (D-15). Unlike recording, it also ends on leaving a server: the point of a scan is the residence
 * the player chose to walk, so it should not follow them to another town unasked. An EMC server hop
 * fires JOIN but not DISCONNECT (D-50), so both are watched.
 */
public final class AreaScanner {

	private static final int TICKS_BETWEEN_LOOKS = 10;

	/** A street takes a second or two to cross, and saying so every time is only noise (D-51). */
	private static final int LOOKS_OFF_PLOT_BEFORE_SAYING = 3;

	private static final TownGrid GRID = TownGrid.bundled();

	private static String townDimension = TownGrid.TOWN_DIMENSION;

	private static AreaScan scan;
	private static int untilNextLook;
	private static boolean placeKnown;
	private static TownGrid.Plot plotUnderfoot;
	private static int looksOffPlot;
	private static CaptureRecord.Residence residenceSaid;
	private static String stoppedByDisconnect;

	private AreaScanner() {
	}

	public static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(AreaScanner::tick);
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> endOnLeaving());
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> endOnLeaving());
	}

	private static void endOnLeaving() {
		if (scan != null) {
			stoppedByDisconnect = "the area scan stopped when you left that server. " + summary()
					+ " /scribe scan on to start another.";
			scan = null;
		}
	}

	/**
	 * Lets the dev capture probe scan its own single-player world, which has no town dimension. The
	 * only caller is that probe, which a built jar cannot arm (D-26); it is the same kind of seam as
	 * {@code ScribeFeedback.redirect}.
	 */
	public static void treatAsTown(String dimension) {
		townDimension = dimension;
	}

	public static boolean isOn() {
		return scan != null;
	}

	/** {@return the one-line state for {@code /scribe status}} */
	public static String statusLine() {
		return "Area scan ON: " + summary() + " /scribe scan off to stop.";
	}

	/** {@return what to tell the player} Starting a scan already running changes nothing. */
	public static String start(Minecraft client) {
		if (!Config.MODE_2_AVAILABLE) {
			return "The area scan is switched off in this build.";
		}

		if (scan != null) {
			return statusLine();
		}

		// Switching a scan on is a deliberate act, like /scribe on, so it may create the settings file.
		ConfigService.ensureFile(client);
		scan = new AreaScan(Instant.now() + "-" + HexFormat.of().toHexDigits((short) ThreadLocalRandom.current().nextInt()));
		untilNextLook = 0;
		placeKnown = false;
		plotUnderfoot = null;
		looksOffPlot = 0;
		residenceSaid = null;

		return "Area scan ON: reading shop signs within " + AreaScan.RANGE + " blocks (a "
				+ (2 * AreaScan.RANGE + 1) + "-block cube), only on the plot you are standing on."
				+ " Walk around to collect them. Run /res info once on each plot, at any point, to tag its signs."
				+ " /scribe scan off to stop.";
	}

	/** {@return what to tell the player} */
	public static String stop() {
		if (scan == null) {
			return "No area scan is running.";
		}

		String summary = summary();
		scan = null;
		return "Area scan stopped. " + summary + " /scribe export writes " + ExportService.SCAN_FILE + ".";
	}

	/** {@return why a scan ended on its own, once, for the announcement on the next join} */
	public static String takeStopNotice() {
		String notice = stoppedByDisconnect;
		stoppedByDisconnect = null;
		return notice;
	}

	private static String summary() {
		return scan.shopSigns() + " shop sign" + (scan.shopSigns() == 1 ? "" : "s") + " recorded, "
				+ scan.otherSigns() + " other sign" + (scan.otherSigns() == 1 ? "" : "s") + " ignored.";
	}

	private static void tick(Minecraft client) {
		if (scan == null || --untilNextLook > 0) {
			return;
		}

		untilNextLook = TICKS_BETWEEN_LOOKS;

		if (client.player == null || client.level == null) {
			return;
		}

		String dim = client.level.dimension().identifier().toString();
		String server = ServerWatcher.current(client);
		BlockPos at = client.player.blockPosition();
		Optional<TownGrid.Plot> plot = dim.equals(townDimension)
				? GRID.plotAt(server, at.getX(), at.getZ())
				: Optional.empty();

		announceIfMoved(client, plot.orElse(null), dim);
		backfillTags(client, plot.orElse(null), dim);
		plot.ifPresent(found -> look(client, found, at, dim, server));
	}

	/** Writes the tag onto signs read before {@code /res info} was run on their plot, and says so (D-51). */
	private static void backfillTags(Minecraft client, TownGrid.Plot underfoot, String dim) {
		List<CaptureRecord> tagged = scan.backfill(waiting -> ResidenceWatcher.currentOn(dim, waiting));
		tagged.forEach(record -> CaptureService.appendScan(client, record));

		CaptureRecord.Residence here = underfoot == null ? null : ResidenceWatcher.currentOn(dim, underfoot);

		if (here != null && !here.equals(residenceSaid)) {
			residenceSaid = here;
			ScribeFeedback.scanNote(client, "signs on this plot are tagged " + here.name()
					+ (tagged.isEmpty() ? "." : ", including " + tagged.size() + " earlier " + (tagged.size() == 1 ? "sign." : "signs.")), ChatFormatting.GREEN);
		} else if (!tagged.isEmpty()) {
			ScribeFeedback.scanNote(client, "tagged " + tagged.size() + " earlier " + (tagged.size() == 1 ? "sign." : "signs."), ChatFormatting.GREEN);
		}
	}

	private static void look(Minecraft client, TownGrid.Plot plot, BlockPos at, String dim, String server) {
		Position player = new Position(at.getX(), at.getY(), at.getZ());
		ContainerCapture.ItemResolver resolver = ResolverService.forClient(client);
		AreaScan.Observation observation = new AreaScan.Observation(Instant.now(),
				client.player.getGameProfile().name(), dim, server, plot, ResidenceWatcher.currentOn(dim, plot));
		int before = scan.shopSigns();
		int range = AreaScan.RANGE;

		for (BlockPos pos : BlockPos.betweenClosed(at.offset(-range, -range, -range), at.offset(range, range, range))) {
			if (AreaScan.readable(plot, player, new Position(pos.getX(), pos.getY(), pos.getZ()))) {
				SignReader.readShopCapable(client.level, pos)
						.flatMap(sign -> scan.offer(observation, sign, resolver))
						.ifPresent(record -> CaptureService.appendScan(client, record));
			}
		}

		if (scan.shopSigns() > before) {
			ScribeFeedback.scanCount(scan.shopSigns());
		}
	}

	/** Says so when the player crosses onto a plot or off one, because that changes what is being read. */
	private static void announceIfMoved(Minecraft client, TownGrid.Plot plot, String dim) {
		if (plot == null && placeKnown && plotUnderfoot != null && ++looksOffPlot < LOOKS_OFF_PLOT_BEFORE_SAYING) {
			return;
		}

		if (plot != null) {
			looksOffPlot = 0;
		}

		if (placeKnown && Objects.equals(plot, plotUnderfoot)) {
			return;
		}

		placeKnown = true;
		plotUnderfoot = plot;
		looksOffPlot = 0;

		CaptureRecord.Residence known = plot == null ? null : ResidenceWatcher.currentOn(dim, plot);

		if (plot == null) {
			ScribeFeedback.scanNote(client, "not on a known town plot, so nothing is being read here.",
					ChatFormatting.GRAY);
		} else if (known == null) {
			residenceSaid = null;
			ScribeFeedback.scanNote(client, "reading this plot. Run /res info to tag its signs with the residence.",
					ChatFormatting.YELLOW);
		} else {
			residenceSaid = known;
			ScribeFeedback.scanNote(client, "reading " + known.name() + ".", ChatFormatting.GREEN);
		}
	}
}
