package com.github.polymertim.emcshopscribe.mod.dev;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import com.github.polymertim.emcshopscribe.core.CaptureLog;
import com.github.polymertim.emcshopscribe.core.CaptureRecord;
import com.github.polymertim.emcshopscribe.core.Config;
import com.github.polymertim.emcshopscribe.core.ExportScope;
import com.github.polymertim.emcshopscribe.core.ScanCsv;
import com.github.polymertim.emcshopscribe.core.ShopkeeperCsv;
import com.github.polymertim.emcshopscribe.mod.AreaScanner;
import com.github.polymertim.emcshopscribe.mod.CaptureService;
import com.github.polymertim.emcshopscribe.mod.ConfigService;
import com.github.polymertim.emcshopscribe.mod.ExportService;
import com.github.polymertim.emcshopscribe.mod.RecordingState;
import com.github.polymertim.emcshopscribe.mod.ResidenceWatcher;
import com.github.polymertim.emcshopscribe.mod.ResolverService;
import com.github.polymertim.emcshopscribe.mod.ScribeCommand;
import com.github.polymertim.emcshopscribe.mod.ScribeFeedback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.FileUtil;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Everything Mode 1 must do, run end to end in a real client instead of asserted by hand:
 *
 * <ol>
 *   <li>opening a shop container while recording is <b>off</b> writes nothing — checked as the
 *       absence of the log file, not as the absence of chat (D-14);</li>
 *   <li>opening the same container while recording is <b>on</b> produces one correct record — right
 *       container, right sign, right stock, resolved from the contents;</li>
 *   <li>opening a container with <b>no shop sign</b> on it adds nothing at all (D-13);</li>
 *   <li>a <b>double chest</b> signed on the far half links, and files under the lower half (D-16a);</li>
 *   <li>a <b>hopper-fed barrel</b> with a <b>legacy uncoloured sign</b> captures with the feeder flag
 *       set — the owner's real shop is barrels, and EMC never colour-formatted its old signs;</li>
 *   <li>the <b>priority rule</b> (D-17): a sign with a chest below it and a barrel attached to it
 *       sells from the chest, so opening the barrel records nothing and opening the chest records a
 *       flagged tie;</li>
 *   <li><b>two signs on one barrel</b> write two records, each resolved to its own item (D-19);</li>
 *   <li><b>the tags</b>: a fabricated {@code Empire Minecraft » SMP5} tab header and a
 *       pasted {@code /res info} block tag the next record {@code smp5} and
 *       {@code FierendenMDS-2}, while every record captured before them carries neither — and an
 *       edited config file reaches the capture path;</li>
 *   <li><b>switching off mid-session</b>: re-opening a captured shop after
 *       {@code /scribe off} adds no record, no chat line and <b>not one byte</b> to the log;</li>
 *   <li><b>the exports</b>: the log becomes the CSV EMC Shopkeeper imports — one row per
 *       shop, the same shop captured twice counted once, and the shared barrel's stock split between
 *       the two signs that sell it;</li>
 *   <li><b>a window resize with the container open</b>: the capture still arrives. This
 *       is a regression case — the client's layout pass used to throw the mod's own screen listeners
 *       away and the capture vanished in silence.</li>
 *   <li><b>a hopper under the sign</b> (D-30): EMC sells from hoppers too, and Below beats
 *       Attached, so a sign hung on a barrel with a hopper beneath it sells from the <b>hopper</b> —
 *       opening the barrel records nothing and opening the hopper records the shop. Also a
 *       regression case: before the container set was widened the mod reported the barrel.</li>
 *   <li><b>somebody else's shop</b> (D-36): a shop sign owned by another account writes
 *       nothing — checked as bytes, not as silence — and says whose shop it was. On EMC this is
 *       reachable for real, through a residence preview flag.</li>
 * </ol>
 *
 * <p>Throughout, the mod's chat is redirected here rather than to the screen, so "one visible
 * confirmation per captured shop" (2.4's Done-when) is checked as text rather than assumed.
 *
 * <p>It builds its own scene in a throwaway flat world — EMC-style signs fabricated by the recipe
 * the sign probe measured — drives the player through the cases, reads back the capture log, screenshots
 * the scene and stops the game. Run it with:
 *
 * <pre>gradlew runCaptureProbe</pre>
 *
 * <p><b>Dev-only</b>, exactly like {@link SignNbtProbe}: registered only when the system property
 * {@code emcscribe.captureProbe} is set, which only that run config sets. It is one of the two
 * places in the mod that issue commands and the only one that simulates a click, both against the
 * single-player dev server — it cannot reach EMC, so the D-07 invariant is untouched.
 */
public final class CaptureProbe {

	private static final Logger LOGGER = LoggerFactory.getLogger("emcshopscribe-capture-probe");

	/** Flat-world ground is at y=-61; -60 is the first air layer. */
	private static final BlockPos SHOP_CHEST = new BlockPos(2, -60, 0);
	private static final BlockPos SHOP_SIGN = new BlockPos(2, -60, 1);
	private static final BlockPos PLAIN_CHEST = new BlockPos(5, -60, 0);

	/**
	 * A double chest with its sign on the FAR half from the one the player opens — the arrangement
	 * that catches a linking search which only looks at the clicked block, and an anchor that moves
	 * depending on which half was clicked.
	 */
	private static final BlockPos DOUBLE_WEST = new BlockPos(8, -60, 0);
	private static final BlockPos DOUBLE_EAST = new BlockPos(9, -60, 0);
	private static final BlockPos DOUBLE_SIGN = new BlockPos(9, -60, 1);
	private static final String DOUBLE_ITEM_TEXT = "Lime Gl Tcotta";

	private static final String SOLD_ITEM = "minecraft:deepslate_lapis_ore";
	private static final int SOLD_COUNT = 17;
	private static final String SIGN_ITEM_TEXT = "Dpslt Lapis Ore";

	/**
	 * The link-rule scenes. A <b>barrel</b> because the owner's real shop is entirely barrels (0.7 C10),
	 * fed by a hopper (§3), and carrying a <b>legacy uncoloured sign</b> — the kind EMC never
	 * retro-fitted with price colouring and which must still parse as a shop.
	 */
	private static final BlockPos BARREL = new BlockPos(12, -60, 0);
	private static final BlockPos BARREL_SIGN = new BlockPos(12, -60, 1);
	private static final BlockPos BARREL_HOPPER = new BlockPos(12, -59, 0);
	private static final BlockPos BARREL_DRAIN = new BlockPos(12, -61, 0);
	private static final BlockPos DRAIN_SWITCH = new BlockPos(12, -61, 1);
	private static final String BARREL_ITEM_TEXT = "Cobblestone";

	/**
	 * The priority scene (D-17): one sign with a chest <b>below</b> it and a barrel <b>attached</b>
	 * to it. EMC gives the chest below the shop, so opening the barrel must record nothing at all —
	 * the case the pre-0.7 container-side search got wrong, because the sign looks perfectly linked
	 * from the barrel's point of view.
	 */
	private static final BlockPos PRIORITY_SIGN = new BlockPos(16, -60, 1);
	private static final BlockPos PRIORITY_BARREL = new BlockPos(16, -60, 0);
	private static final BlockPos PRIORITY_CHEST = new BlockPos(16, -61, 1);
	private static final String PRIORITY_ITEM_TEXT = "Deepslate Tiles";

	/**
	 * The one sign whose answer depends on whether a catalog is loaded: EMC's catalog calls oak
	 * planks <b>Oak Plank</b>, singular, and keeps "Oak Planks" only as an alias. Kept deliberately —
	 * it is the case that proves the mod writes the catalog's spelling and still counts the stock,
	 * which a scene of items whose two names happen to agree would quietly skip.
	 */
	private static final String PLANKS_SIGN_TEXT = "Oak Planks";

	/**
	 * The hopper scene (D-30): a barrel with a sign hung on it, and a <b>hopper directly below the
	 * sign</b>. EMC sells from hoppers, and <b>Below beats Attached</b>, so the shop is the hopper —
	 * opening the barrel must record nothing and opening the hopper must record the shop.
	 *
	 * <p>It is the build the owner described in one sentence: <i>"you can see how it is possible to
	 * arrange a build in such a way that you unintentionally are selling from your hopper instead of
	 * your container."</i> Before 4.5 the mod could not see hoppers at all, so it confidently reported
	 * the barrel — the wrong container's stock, under a record that looks perfectly ordinary.
	 *
	 * <p>The hopper points down into plain ground and has nothing above it but the sign, so its stock
	 * sits still for the length of the probe without needing to be switched off.
	 */
	private static final BlockPos HOPPER_BARREL = new BlockPos(24, -60, 0);
	private static final BlockPos HOPPER_SIGN = new BlockPos(24, -60, 1);
	private static final BlockPos HOPPER_SHOP = new BlockPos(24, -61, 1);
	private static final String HOPPER_ITEM_TEXT = "Diamond";
	private static final int HOPPER_STOCK = 7;

	/** Two shop signs selling two items out of one barrel (D-19) — normal EMC shop design. */
	private static final BlockPos SHARED_BARREL = new BlockPos(20, -60, 0);
	private static final BlockPos SHARED_SIGN_WALL = new BlockPos(20, -60, 1);
	private static final BlockPos SHARED_SIGN_TOP = new BlockPos(20, -59, 0);

	/**
	 * The area-scan scene (D-47), on smp5's grid: the player stands at the east edge of the plot at
	 * x 10-69, so the cube reaches across the 4-wide street to the next plot. That is the arrangement
	 * the radius alone gets wrong.
	 */
	private static final BlockPos SCAN_PLAYER = new BlockPos(69, -60, 30);
	private static final BlockPos SCAN_NEAR = new BlockPos(65, -60, 30);
	/** 6 away on all three axes: in the cube, 10.4 blocks away, and outside any 6-block sphere. */
	private static final BlockPos SCAN_CORNER = new BlockPos(63, -54, 36);
	private static final BlockPos SCAN_FOREIGN = new BlockPos(66, -60, 30);
	private static final BlockPos SCAN_NOT_SHOP = new BlockPos(67, -60, 30);
	private static final BlockPos SCAN_TAGGED = new BlockPos(64, -60, 30);
	/** 7 away on one axis, and nothing else wrong with it. */
	private static final BlockPos SCAN_TOO_FAR = new BlockPos(62, -60, 30);
	private static final BlockPos SCAN_STREET = new BlockPos(71, -60, 30);
	private static final BlockPos SCAN_NEIGHBOUR = new BlockPos(74, -60, 30);
	/** A CHOOSE sign: a shop with no item on it, recorded with its price (D-52). */
	private static final BlockPos SCAN_CHOOSE = new BlockPos(65, -60, 33);
	private static final String CHOOSE_TEXT = "[CHOOSE]";
	private static final String SCAN_STRANGER = "SomeStranger";

	private static int recordsBeforeScan;
	private static long logBytesBeforeScanStop;
	private static long logBytesAfterArrival;

	/** The tagging scene is not built out of blocks — it is what EMC tells the client (§5). */
	private static final String TAB_HEADER = "Empire Minecraft » SMP5";
	private static final String EXPECTED_SERVER = "smp5";
	private static final String RES_NAME = "FierendenMDS-2";
	private static final String SIGN_OWNER = "FierendenMDS";

	/** The owner's own {@code /res info} output, verbatim (research/sign-ground-truth.md D3). */
	private static final String[] RES_INFO_BLOCK = {
			"~~  Residence Info  ~~",
			"Residence: " + RES_NAME,
			"Owner: " + SIGN_OWNER,
			"Address: 5496",
			"Derelict Status: In 30 days",
			"Area Flags: -container{+preview|-lectern}, +move, -use",
	};

	/**
	 * What {@code /res info} shows on the plot next door, so the two plots' tags can be told apart. It
	 * names a sub-zone, as EMC does when the player stands in one, and the plot is tagged with the
	 * residence before the dot (D-52).
	 */
	private static final String[] RES_INFO_NEIGHBOUR = {
			"~~  Residence Info  ~~",
			"Residence: ProbeNeighbour-1.Market",
			"Owner: " + "SomeStranger",
			"Address: 5588",
			"Derelict Status: In 30 days",
			"Area Flags: -container, +move, -use",
	};

	/** The working spelling the sign probe established — messages as native NBT text components. */
	private static final String SHOP_SIGN_MESSAGES =
			"[{text:\"FierendenMDS\"},"
					+ "{text:\"1\"},"
					+ "{text:\"\",extra:[{text:\"B 10K\",color:\"green\"},{text:\" : \"},{text:\"1K S\",color:\"red\"}]},"
					+ "{text:\"" + SIGN_ITEM_TEXT + "\"}]";

	private static final int STARTUP_TICKS = 100;

	private static int clientTicks;
	private static boolean worldRequested;
	private static boolean built;
	private static int step = -1;
	private static final List<String> FAILURES = new ArrayList<>();

	/** Everything the mod said in chat since the last check — see {@link #chatSinceLastCheck()}. */
	private static final List<String> CHAT = new ArrayList<>();

	/** Everything the mod showed above the hotbar, kept apart so a check can tell the two routes apart. */
	private static final List<String> OVERLAY = new ArrayList<>();

	/** Case 9's baseline: the log's size the moment recording was switched off. */
	private static long logBytesBeforeOff;

	/** Case 11's baseline: how many records existed before the resize case ran. */
	private static int recordsBeforeResize;

	/** Case 12's baseline: how many records existed before the hopper-shop case ran. */
	private static int recordsBeforeHopperShop;

	/** Case 13's baseline: how many records existed before the foreign-shop case ran. */
	private static int recordsBeforeForeign;

	/** Case 13's baseline: the log's size, so "nothing written" is checked as bytes (D-13's standard). */
	private static long logBytesBeforeForeign;

	private CaptureProbe() {
	}

	public static void register() {
		LOGGER.info("PROBE: capture probe armed — will build a scene, drive fourteen cases and stop the game.");
		ScribeFeedback.redirectOverlay(message -> OVERLAY.add(message.getString()));
		ScribeFeedback.redirect(message -> {
			String line = message.getString();
			CHAT.add(line);
			LOGGER.info("PROBE: chat — {}", line);
		});
		ClientTickEvents.END_CLIENT_TICK.register(CaptureProbe::onClientTick);
		ServerTickEvents.END_SERVER_TICK.register(CaptureProbe::onServerTick);
	}

	/** {@return the chat lines since the previous call} The list is cleared by reading it. */
	private static List<String> chatSinceLastCheck() {
		List<String> lines = List.copyOf(CHAT);
		CHAT.clear();
		return lines;
	}

	// ---------------------------------------------------------------- world + scene

	private static void onClientTick(Minecraft client) {
		if (!worldRequested) {
			if (++clientTicks == STARTUP_TICKS) {
				worldRequested = true;
				client.options.onboardAccessibility = false;
				client.options.save();
				clearPreviousLog(client);
				createWorld(client);
			}

			return;
		}

		if (!built || step < 0) {
			return;
		}

		drive(client, step++);
	}

	private static void createWorld(Minecraft client) {
		try {
			String name = FileUtil.findAvailableName(client.getLevelSource().getBaseDir(), "scribe-capture", "");
			// 26.2 reshaped this: difficulty, hardcore and locked moved into a
			// DifficultySettings record, game rules left LevelSettings altogether — the probe sets the
			// two it cares about by command a few lines further down — and SAFE_MODE is gone, DEFAULT
			// being the constant that remains. A throwaway flat creative world either way.
			LevelSettings levelInfo = new LevelSettings(name, GameType.CREATIVE,
					new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false),
					true, WorldDataConfiguration.DEFAULT);
			LOGGER.info("PROBE: creating flat creative world '{}'", name);
			client.createWorldOpenFlows()
					.createFreshLevel(name, levelInfo, WorldOptions.testWorldWithRandomSeed(), WorldPresets::createTestWorldDimensions,
							client.gui.screen());
		} catch (IOException e) {
			LOGGER.error("PROBE: could not create the probe world", e);
		}
	}

	/** A probe that starts with yesterday's log cannot tell "wrote nothing" from "wrote nothing new". */
	private static void clearPreviousLog(Minecraft client) {
		Path directory = CaptureService.logFile(client).getParent();

		if (!Files.exists(directory)) {
			return;
		}

		try (Stream<Path> files = Files.walk(directory)) {
			for (Path path : files.sorted(Comparator.reverseOrder()).toList()) {
				Files.delete(path);
			}

			LOGGER.info("PROBE: cleared the previous capture log at {}", directory);
		} catch (IOException e) {
			LOGGER.error("PROBE: could not clear {}", directory, e);
		}
	}

	private static void onServerTick(MinecraftServer server) {
		if (built || server.getPlayerList().getPlayerCount() == 0) {
			return;
		}

		built = true;

		run(server, "gamerule doDaylightCycle false");
		run(server, "time set noon");
		run(server, "weather clear");

		// Clear the headroom over the whole scene before building anything.
		//
		// This is not tidiness, it is the fix for a real failure: on 26.2 every *chest* case failed
		// with "the interaction did not open anything" while barrels and hoppers opened normally.
		// A chest refuses to open when the block above it is solid — barrels and hoppers have no such
		// rule — and 26.2's test-world preset does not leave y=-59 empty the way the old one did. So
		// the scene was fine and the chests were simply lidded. Clearing the air above makes the probe
		// independent of whatever terrain the preset generates, which it should always have been.
		run(server, "fill 0 -61 -2 30 -61 4 minecraft:stone");
		run(server, "fill 0 -60 -2 30 -50 4 minecraft:air");

		// The shop: a chest with stock, and an EMC-style sign hung on its south face.
		run(server, "setblock " + coords(SHOP_CHEST) + " minecraft:chest[facing=south]");
		run(server, "item replace block " + coords(SHOP_CHEST) + " container.0 with " + SOLD_ITEM + " " + SOLD_COUNT);
		run(server, "setblock " + coords(SHOP_SIGN) + " minecraft:oak_wall_sign[facing=south]");
		run(server, "data modify block " + coords(SHOP_SIGN) + " front_text.messages set value " + SHOP_SIGN_MESSAGES);

		// The control: a stocked chest that is nobody's shop.
		run(server, "setblock " + coords(PLAIN_CHEST) + " minecraft:chest[facing=south]");
		run(server, "item replace block " + coords(PLAIN_CHEST) + " container.0 with minecraft:cobblestone 64");

		// A double chest, signed on its east half only.
		run(server, "setblock " + coords(DOUBLE_WEST) + " minecraft:chest[facing=south,type=right]");
		run(server, "setblock " + coords(DOUBLE_EAST) + " minecraft:chest[facing=south,type=left]");
		run(server, "item replace block " + coords(DOUBLE_WEST) + " container.0 with minecraft:lime_glazed_terracotta 64");
		run(server, "setblock " + coords(DOUBLE_SIGN) + " minecraft:oak_wall_sign[facing=south]");
		run(server, "data modify block " + coords(DOUBLE_SIGN) + " front_text.messages set value "
				+ "[{text:\"FierendenMDS\"},{text:\"64\"},{text:\"\",extra:[{text:\"B 128\",color:\"green\"}]},"
				+ "{text:\"" + DOUBLE_ITEM_TEXT + "\"}]");

		buildBarrelShop(server);
		buildPriorityScene(server);
		buildSharedBarrel(server);
		buildHopperShop(server);

		// One standing spot within reach of both chests, looking north at them.
		run(server, "tp @p 3.5 -60 3.5 180 0");

		step = 0;
	}

	/** A hopper-fed barrel whose sign has no colour at all — an EMC shop older than the styling. */
	private static void buildBarrelShop(MinecraftServer server) {
		run(server, "setblock " + coords(BARREL) + " minecraft:barrel[facing=south]");
		run(server, "item replace block " + coords(BARREL) + " container.0 with minecraft:cobblestone 12");
		run(server, "setblock " + coords(BARREL_HOPPER) + " minecraft:hopper[facing=down]");

		// A hopper below drains the shop (§3). Kept switched off by the redstone block beside it, so
		// it flags as a drain without quietly emptying the barrel while the probe is still running.
		run(server, "setblock " + coords(BARREL_DRAIN) + " minecraft:hopper[facing=south]");
		run(server, "setblock " + coords(DRAIN_SWITCH) + " minecraft:redstone_block");

		run(server, "setblock " + coords(BARREL_SIGN) + " minecraft:oak_wall_sign[facing=south]");
		run(server, "data modify block " + coords(BARREL_SIGN) + " front_text.messages set value "
				+ "[{text:\"FierendenMDS\"},{text:\"16\"},{text:\"B 4\"},{text:\"" + BARREL_ITEM_TEXT + "\"}]");
	}

	private static void buildPriorityScene(MinecraftServer server) {
		run(server, "setblock " + coords(PRIORITY_BARREL) + " minecraft:barrel[facing=south]");
		run(server, "item replace block " + coords(PRIORITY_BARREL) + " container.0 with minecraft:diamond 5");
		run(server, "setblock " + coords(PRIORITY_CHEST) + " minecraft:chest[facing=south]");
		run(server, "item replace block " + coords(PRIORITY_CHEST) + " container.0 with minecraft:deepslate_tiles 32");
		run(server, "setblock " + coords(PRIORITY_SIGN) + " minecraft:oak_wall_sign[facing=south]");
		run(server, "data modify block " + coords(PRIORITY_SIGN) + " front_text.messages set value "
				+ "[{text:\"FierendenMDS\"},{text:\"64\"},{text:\"\",extra:[{text:\"B 64\",color:\"green\"}]},"
				+ "{text:\"" + PRIORITY_ITEM_TEXT + "\"}]");
	}

	private static void buildSharedBarrel(MinecraftServer server) {
		run(server, "setblock " + coords(SHARED_BARREL) + " minecraft:barrel[facing=south]");
		run(server, "item replace block " + coords(SHARED_BARREL) + " container.0 with minecraft:stone 20");
		run(server, "item replace block " + coords(SHARED_BARREL) + " container.1 with minecraft:oak_planks 30");

		// Attached to the barrel's south face…
		run(server, "setblock " + coords(SHARED_SIGN_WALL) + " minecraft:oak_wall_sign[facing=south]");
		run(server, "data modify block " + coords(SHARED_SIGN_WALL) + " front_text.messages set value "
				+ "[{text:\"FierendenMDS\"},{text:\"64\"},{text:\"\",extra:[{text:\"B 8\",color:\"green\"}]},"
				+ "{text:\"Stone\"}]");

		// …and standing on top of it, which finds the same barrel one tier higher up the order.
		run(server, "setblock " + coords(SHARED_SIGN_TOP) + " minecraft:oak_sign[rotation=8]");
		run(server, "data modify block " + coords(SHARED_SIGN_TOP) + " front_text.messages set value "
				+ "[{text:\"FierendenMDS\"},{text:\"64\"},{text:\"\",extra:[{text:\"B 16\",color:\"green\"}]},"
				+ "{text:\"" + PLANKS_SIGN_TEXT + "\"}]");
	}

	/** A shop that sells out of a hopper because a hopper happens to sit under its sign (D-30). */
	private static void buildHopperShop(MinecraftServer server) {
		run(server, "setblock " + coords(HOPPER_BARREL) + " minecraft:barrel[facing=south]");
		// Deliberately a different item: if the mod ever links the barrel again, the record says so.
		run(server, "item replace block " + coords(HOPPER_BARREL) + " container.0 with minecraft:dirt 64");

		run(server, "setblock " + coords(HOPPER_SHOP) + " minecraft:hopper[facing=down]");
		run(server, "item replace block " + coords(HOPPER_SHOP) + " container.0 with minecraft:diamond " + HOPPER_STOCK);

		run(server, "setblock " + coords(HOPPER_SIGN) + " minecraft:oak_wall_sign[facing=south]");
		run(server, "data modify block " + coords(HOPPER_SIGN) + " front_text.messages set value "
				+ "[{text:\"FierendenMDS\"},{text:\"1\"},{text:\"\",extra:[{text:\"B 100\",color:\"green\"}]},"
				+ "{text:\"" + HOPPER_ITEM_TEXT + "\"}]");
	}

	// ---------------------------------------------------------------- the three cases

	private static void drive(Minecraft client, int tick) {
		switch (tick) {
			case 20 -> checkScene(client);

			// Case 1 — recording is off (the default; nothing has switched it on).
			case 30 -> open(client, SHOP_CHEST);
			case 50 -> close(client);
			case 70 -> checkNothingWritten(client);
			case 75 -> checkJoinAnnouncement();

			// Case 2 — recording on, same container.
			case 80 -> {
				RecordingState.set(true);
				// What /scribe on does besides flipping the switch: the settings file appears at the
				// moment the player asks for recording, never before it.
				ConfigService.ensureFile(client);
				LOGGER.info("PROBE: recording switched ON");
			}
			case 85 -> checkDefaultConfigWritten(client);
			// The shops here are signed FierendenMDS and the dev client logs in as something else,
			// so without this every case below is somebody else's shop and D-36 records nothing.
			// Case 13 takes it away again to prove that is exactly what happens.
			case 86 -> configureAccounts(client, SIGN_OWNER);
			case 90 -> open(client, SHOP_CHEST);
			case 110 -> close(client);
			case 130 -> checkShopCaptured(client);

			// Case 3 — a container with no shop sign, while still recording.
			case 140 -> open(client, PLAIN_CHEST);
			case 160 -> close(client);
			case 180 -> checkNoSignAddedNothing(client);

			case 190 -> Screenshot.grab(client, false);

			// Case 4 — a double chest, opened by the half that does NOT carry the sign.
			case 200 -> serverCommand(client, "tp @p 8.5 -60 3.5 180 0");
			case 220 -> open(client, DOUBLE_WEST);
			case 240 -> close(client);
			case 260 -> checkDoubleChestCaptured(client);

			// Case 5 — a hopper-fed barrel with a legacy uncoloured sign.
			case 280 -> serverCommand(client, "tp @p 12.5 -60 3.5 180 0");
			case 300 -> open(client, BARREL);
			case 320 -> close(client);
			case 340 -> checkBarrelCaptured(client);

			// Case 6 — the priority rule: the sign's chest is BELOW it, so the barrel it is
			// attached to sells nothing and must record nothing.
			case 350 -> serverCommand(client, "tp @p 16.5 -60 3.5 180 0");
			case 370 -> open(client, PRIORITY_BARREL);
			case 390 -> close(client);
			case 410 -> checkAttachedBarrelIgnored(client);
			case 420 -> open(client, PRIORITY_CHEST);
			case 440 -> close(client);
			case 460 -> checkPriorityChestCaptured(client);

			// Case 7 — two signs, two items, one barrel.
			case 470 -> serverCommand(client, "tp @p 20.5 -60 3.5 180 0");
			case 490 -> open(client, SHARED_BARREL);
			case 510 -> close(client);
			case 530 -> checkSharedBarrelCaptured(client);

			// Two signs, one barrel — the scene worth having a picture of.
			case 535 -> Screenshot.grab(client, false);

			// Case 8 — the tags. Everything captured so far was on an untagged client;
			// now EMC's two announcements arrive and the same shop is captured again.
			case 550 -> sendTabHeader(client);
			case 560 -> sendResidenceInfo(client);
			case 580 -> serverCommand(client, "tp @p 3.5 -60 3.5 180 0");
			case 600 -> open(client, SHOP_CHEST);
			case 620 -> close(client);
			case 640 -> checkTagsApplied(client);

			// Case 9 — switched off mid-session: the same shop that just captured must now leave
			// the log untouched, to the byte.
			case 660 -> {
				RecordingState.set(false);
				chatSinceLastCheck();
				logBytesBeforeOff = CaptureService.logBytes(client);
				LOGGER.info("PROBE: recording switched OFF ({} bytes of log)", logBytesBeforeOff);
			}
			case 670 -> open(client, SHOP_CHEST);
			case 690 -> close(client);
			case 710 -> checkOffWritesNothing(client);
			case 715 -> checkStatusReadout(client);

			// Case 10 — the exports, over everything the other nine cases captured.
			case 720 -> checkExport(client);

			// Case 11 — a window resize while the container is open must not cost the capture.
			// Deliberately last, so it cannot disturb the record counts the earlier cases assert.
			case 730 -> {
				RecordingState.set(true);
				chatSinceLastCheck();
				recordsBeforeResize = readLog(client).size();
				LOGGER.info("PROBE: recording switched back ON ({} records so far)", recordsBeforeResize);
			}
			case 735 -> serverCommand(client, "tp @p 3.5 -60 3.5 180 0");
			case 750 -> open(client, SHOP_CHEST);
			case 770 -> resizeOpenScreen(client);
			case 790 -> close(client);
			case 810 -> checkCaptureSurvivedResize(client);

			// Case 12 — a hopper under the sign beats the barrel the sign hangs on (D-30).
			// Counts are taken here rather than hard-coded, so this case cannot be broken by an
			// earlier one changing how much it captures.
			case 820 -> {
				recordsBeforeHopperShop = readLog(client).size();
				chatSinceLastCheck();
				serverCommand(client, "tp @p 24.5 -60 3.5 180 0");
			}
			case 840 -> open(client, HOPPER_BARREL);
			case 860 -> close(client);
			case 880 -> checkHopperShopBarrelIgnored(client);
			case 890 -> open(client, HOPPER_SHOP);
			case 910 -> close(client);
			case 930 -> checkHopperShopCaptured(client);

			case 935 -> Screenshot.grab(client, false);

			// Case 13 — somebody else's shop is not recorded (D-36). The scene needs no new
			// blocks: take the account away and every shop here belongs to a stranger, which is what
			// a residence preview flag makes real on EMC.
			case 950 -> {
				recordsBeforeForeign = readLog(client).size();
				logBytesBeforeForeign = CaptureService.logBytes(client);
				chatSinceLastCheck();
				configureAccounts(client, "SomebodyElse");
				serverCommand(client, "tp @p 3.5 -60 3.5 180 0");
			}
			case 970 -> open(client, SHOP_CHEST);
			case 990 -> close(client);
			case 1010 -> checkForeignShopNotRecorded(client);

			// Case 14 — the area scan (D-47). Case 8's fabricated tab header makes this smp5, whose grid
			// has a plot at x 10-69, a 4-wide street at x 70-73 and the next plot from x 74. First a
			// /res info read in the street at x=3, which must not tag anything on a plot.
			case 1015 -> {
				// Case 8 read a /res info at x=20, on this plot, and a plot keeps its tag for the whole visit.
				ResidenceWatcher.forget();
				serverCommand(client, "tp @p 3.5 -60 3.5 180 0");
			}
			case 1022 -> sendResidenceInfo(client);
			case 1030 -> serverCommand(client, "tp @p " + (SCAN_PLAYER.getX() + 0.5) + " -60 " + (SCAN_PLAYER.getZ() + 0.5) + " 180 0");
			case 1040 -> buildScanScene(client);
			case 1070 -> {
				chatSinceLastCheck();
				recordsBeforeScan = readLog(client).size();
			}
			case 1090 -> checkNoScanNoRecords(client);
			case 1092 -> {
				String line = AreaScanner.start(client);
				expectChat(line, "Area scan ON", "13-block cube", "/res info");
			}
			case 1120 -> checkWrongDimensionReadsNothing(client);
			case 1122 -> AreaScanner.treatAsTown(client.level.dimension().identifier().toString());
			case 1160 -> checkScanReadsOnlyTheCubeOnThisPlot(client);
			case 1162 -> sendResidenceInfo(client);
			case 1175 -> placeScanSign(client, SCAN_TAGGED, SIGN_OWNER, "Scan Tagged");
			case 1210 -> checkTagAppliesOnThisPlot(client);
			case 1212 -> serverCommand(client, "tp @p 72.5 -60 30.5 180 0");
			case 1250 -> checkStreetReadsNothing(client);
			case 1252 -> serverCommand(client, "tp @p 76.5 -60 30.5 180 0");
			case 1280 -> checkNeighbouringPlotIsItsOwnPlace(client);
			case 1282 -> sendResidenceInfo(client, RES_INFO_NEIGHBOUR);
			case 1300 -> checkTagReachesBackOnThisPlotOnly(client);
			case 1302 -> serverCommand(client, "tp @p " + (SCAN_PLAYER.getX() + 0.5) + " -60 " + (SCAN_PLAYER.getZ() + 0.5) + " 180 0");
			case 1306 -> placeScanSign(client, new BlockPos(68, -60, 30), SIGN_OWNER, "Scan Return");
			case 1340 -> checkPlotKeepsItsTag(client);
			case 1342 -> checkScanExport(client);
			case 1344 -> {
				expectChat(AreaScanner.stop(), "Area scan stopped", "7 shop signs recorded", ExportService.SCAN_FILE);
				logBytesBeforeScanStop = CaptureService.logBytes(client);
			}
			case 1346 -> placeScanSign(client, new BlockPos(68, -60, 31), SIGN_OWNER, "Scan After Stop");
			case 1380 -> checkStoppedScanWritesNothing(client);
			case 1382 -> expectChat(AreaScanner.start(client), "Area scan ON");
			case 1384 -> sendResidenceInfo(client);
			case 1410 -> arriveOnAnotherServer(client);
			case 1412 -> placeScanSign(client, new BlockPos(68, -60, 32), SIGN_OWNER, "Scan After Hop");
			case 1490 -> checkArrivalEndedTheScan(client);
			case 1492 -> checkGameNames(client);

			case 1510 -> finish(client);
			default -> {
			}
		}
	}

	private static void checkScene(Minecraft client) {
		if (client.level == null) {
			fail("no client world");
			return;
		}

		String sign = client.level.getBlockState(SHOP_SIGN).getBlock().toString();
		LOGGER.info("PROBE: scene — shop sign block is {}", sign);

		if (!sign.contains("wall_sign")) {
			fail("the shop sign did not survive placement on the chest: " + sign);
		}
	}

	private static void checkNothingWritten(Minecraft client) {
		Path file = CaptureService.logFile(client);
		Path directory = file.getParent();

		if (Files.exists(file)) {
			fail("recording was OFF but the capture log exists: " + file);
		} else if (Files.exists(directory)) {
			fail("recording was OFF but the mod created " + directory);
		} else {
			LOGGER.info("PROBE: case 1 OK — recording off wrote nothing at all ({} does not exist)", directory);
		}
	}

	private static void checkShopCaptured(Minecraft client) {
		List<CaptureRecord> records = readLog(client);

		if (records.size() != 1) {
			fail("expected exactly 1 record after opening the shop chest, got " + records.size());
			return;
		}

		CaptureRecord record = records.get(0);
		expect("mode", CaptureRecord.Mode.CONTAINER, record.mode());
		expect("sign item text", SIGN_ITEM_TEXT, record.parse().itemText());
		expect("buy price", 10000L, record.parse().buy().amount());
		expect("sell price", 1000L, record.parse().sell().amount());
		expect("sign position", SHOP_SIGN.toShortString(), shortString(record.sign().pos()));
		expect("container position", SHOP_CHEST.toShortString(), shortString(record.container().pos()));
		expect("container slots", 27, record.container().slots());
		expect("stacks in the container", 1, record.container().contents().size());
		expectConfirmed(record, "Deepslate Lapis Lazuli Ore");

		if (!record.container().contents().isEmpty()) {
			CaptureRecord.ItemStack stack = record.container().contents().get(0);
			expect("stocked item", SOLD_ITEM, stack.id());
			expect("stocked count", SOLD_COUNT, stack.count());
		}

		// The colours are the point of fabricating the sign rather than typing it: the parser scores
		// buy-green / sell-red, and only a real capture proves the reader carries them through.
		String runs = String.valueOf(record.sign().frontRuns());

		if (!runs.contains("green") || !runs.contains("red")) {
			fail("the captured sign lost its styling: " + runs);
		}

		// The capture is visible, and it says the three things the owner checks at a glance.
		expectOneChatLine("Deepslate Lapis Lazuli Ore", "buy 10,000r", "sell 1,000r", "17 in stock");

		LOGGER.info("PROBE: case 2 record = {}", record);
	}

	private static void checkNoSignAddedNothing(Minecraft client) {
		List<CaptureRecord> records = readLog(client);

		List<String> chat = chatSinceLastCheck();

		if (records.size() != 1) {
			fail("opening a container with no shop sign changed the log: expected 1 record, got " + records.size());
		} else if (shortString(records.get(0).container().pos()).equals(PLAIN_CHEST.toShortString())) {
			fail("the sign-less chest was captured");
		} else if (!chat.isEmpty()) {
			fail("the sign-less chest should say nothing either, but chat got " + chat);
		} else {
			LOGGER.info("PROBE: case 3 OK — the sign-less chest left no trace (D-13)");
		}
	}

	private static void checkDoubleChestCaptured(Minecraft client) {
		List<CaptureRecord> records = readLog(client);

		if (records.size() != 2) {
			fail("expected 2 records after the double chest, got " + records.size());
			return;
		}

		CaptureRecord record = records.get(1);
		expect("double-chest sign item text", DOUBLE_ITEM_TEXT, record.parse().itemText());
		expect("sign found on the other half", DOUBLE_SIGN.toShortString(), shortString(record.sign().pos()));
		expect("double flag", true, record.container().doubleChest());
		expect("double-chest slots", 54, record.container().slots());

		// Both halves are one container and exports key on this position, so the record must not
		// depend on which half the player happened to click.
		expect("anchor is the lower half", DOUBLE_WEST.toShortString(), shortString(record.container().pos()));
		expectOneChatLine("Lime Glazed Terracotta", "buy 128r per 64", "64 in stock");

		LOGGER.info("PROBE: case 4 record = {}", record);
	}

	private static void checkBarrelCaptured(Minecraft client) {
		CaptureRecord record = recordNumber(client, 3, "the barrel shop");

		if (record == null) {
			return;
		}

		expect("barrel sign item text", BARREL_ITEM_TEXT, record.parse().itemText());
		expect("barrel position", BARREL.toShortString(), shortString(record.container().pos()));
		expect("barrel slots", 27, record.container().slots());
		expect("hopper feeder flag", true, record.container().feeder());
		expect("hopper drain flag", true, record.container().drain());
		expect("stock the hopper did not eat", 12, record.container().contents().get(0).count());

		// The whole point of this scene: no green, no red, still a shop (0.7's legacy-sign finding).
		String runs = String.valueOf(record.sign().frontRuns());

		if (runs.contains("green") || runs.contains("red")) {
			fail("the legacy sign was supposed to be uncoloured: " + runs);
		}

		if (record.parse().notes().stream().noneMatch(note -> note.contains("no colour"))) {
			fail("an uncoloured sign should be noted as legacy: " + record.parse().notes());
		}

		expectConfirmed(record, "Cobblestone");
		expectOneChatLine("Cobblestone", "buy 4r per 16", "12 in stock");
		LOGGER.info("PROBE: case 5 record = {}", record);
	}

	private static void checkAttachedBarrelIgnored(Minecraft client) {
		List<CaptureRecord> records = readLog(client);

		if (records.size() != 3) {
			fail("opening the barrel the sign is ATTACHED to should record nothing — the sign's"
					+ " container is the chest BELOW it (D-17); expected 3 records, got " + records.size());
			return;
		}

		List<String> chat = chatSinceLastCheck();

		if (!chat.isEmpty()) {
			fail("nothing was recorded, so nothing should have been said: " + chat);
			return;
		}

		LOGGER.info("PROBE: case 6a OK — the attached barrel recorded nothing; the sign belongs to the chest below");
	}

	private static void checkPriorityChestCaptured(Minecraft client) {
		CaptureRecord record = recordNumber(client, 4, "the chest below the sign");

		if (record == null) {
			return;
		}

		expect("priority sign item text", PRIORITY_ITEM_TEXT, record.parse().itemText());
		expect("container is the chest below", PRIORITY_CHEST.toShortString(), shortString(record.container().pos()));
		expect("priority tie flagged", true, record.linkAmbiguous());

		if (record.parse().notes().stream().noneMatch(note -> note.contains("the sign hangs on"))) {
			fail("the beaten candidate should be named in the notes: " + record.parse().notes());
		}

		expectConfirmed(record, "Deepslate Tiles");
		// The tie is not just a flag in a file the owner never opens — it says so on screen.
		expectOneChatLine("Deepslate Tiles", "32 in stock", "two containers qualified");
		LOGGER.info("PROBE: case 6b record = {}", record);
	}

	private static void checkSharedBarrelCaptured(Minecraft client) {
		List<CaptureRecord> records = readLog(client);

		if (records.size() != 6) {
			fail("two signs on one barrel should write two records (D-19); expected 6 in total, got "
					+ records.size());
			return;
		}

		CaptureRecord wall = records.get(4);
		CaptureRecord top = records.get(5);

		expect("first shared sign", "Stone", wall.parse().itemText());
		expect("second shared sign", PLANKS_SIGN_TEXT, top.parse().itemText());
		expect("both sold from one barrel", shortString(wall.container().pos()), shortString(top.container().pos()));
		expect("barrel position", SHARED_BARREL.toShortString(), shortString(wall.container().pos()));
		expect("sharing is not ambiguity", false, wall.linkAmbiguous());
		expect("sharing is not ambiguity", false, top.linkAmbiguous());

		// Each sign resolves to ITS item out of the shared inventory — the D-19 confirmation case.
		expectConfirmed(wall, "Stone");
		expectConfirmed(top, planksItem(client));

		if (wall.parse().notes().stream().noneMatch(note -> note.contains("one of 2 shop signs"))) {
			fail("a shared container should be noted as such: " + wall.parse().notes());
		}

		// Two shops out of one barrel is two confirmations — one per shop, not one per container.
		List<String> chat = chatSinceLastCheck();

		if (chat.size() != 2) {
			fail("two signs on one barrel should produce two chat lines, got " + chat);
		} else {
			expectChat(chat.get(0), "Stone", "buy 8r per 64", "20 in stock");
			expectChat(chat.get(1), planksItem(client), "buy 16r per 64", "30 in stock");
		}

		LOGGER.info("PROBE: case 7 records = {} | {}", wall, top);
	}

	// ---------------------------------------------------------------- case 8: the tags

	private static void checkDefaultConfigWritten(Minecraft client) {
		Path file = ConfigService.configFile(client);

		if (!Files.exists(file)) {
			fail("switching recording on should leave a settings file at " + file);
			return;
		}

		try {
			Config written = Config.parse(Files.readString(file, StandardCharsets.UTF_8), CaptureProbe::fail);

			expect("a fresh settings file holds the defaults", Config.defaults(), written);
			LOGGER.info("PROBE: settings file written to {}", file);
		} catch (IOException e) {
			fail("could not read " + file + ": " + e);
		}
	}

	/**
	 * Writes {@code myAccounts} and re-reads the settings — the edit whose effect the capture path
	 * must notice.
	 *
	 * <p>Called twice, for opposite reasons. First at the start, because the dev client logs in as
	 * some throwaway name while the fabricated signs are owned by {@code FierendenMDS}: without the
	 * account, every shop here is somebody else's and D-36 would correctly record none of them.
	 * Then again in <b>case 13</b>, which takes the account away again and proves exactly that.
	 */
	private static void configureAccounts(Minecraft client, String accounts) {
		Path file = ConfigService.configFile(client);
		Config config = new Config(List.of(accounts), "", true, true, 30);

		try {
			Files.writeString(file, config.render(), StandardCharsets.UTF_8);
			ConfigService.reload(client);
			LOGGER.info("PROBE: settings edited — myAccounts = {}", accounts);
		} catch (IOException e) {
			fail("could not write " + file + ": " + e);
		}
	}

	/**
	 * Sends the tab-list header the way EMC does — the real packet, so the client stores it in the
	 * same field {@code ServerWatcher} reads (D-18). Nothing here is client-side make-believe.
	 */
	private static void sendTabHeader(Minecraft client) {
		MinecraftServer server = client.getSingleplayerServer();

		if (server == null) {
			fail("no integrated server to send the tab header from");
			return;
		}

		server.execute(() -> {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				player.connection.send(
						new ClientboundTabListPacket(Component.literal(TAB_HEADER), Component.empty()));
			}

			LOGGER.info("PROBE: tab header set to '{}'", TAB_HEADER);
		});
	}

	/** Pastes the {@code /res info} block into chat, one line at a time, exactly as EMC prints it. */
	private static void sendResidenceInfo(Minecraft client) {
		sendResidenceInfo(client, RES_INFO_BLOCK);
	}

	private static void sendResidenceInfo(Minecraft client, String[] block) {
		for (String line : block) {
			serverCommand(client, "tellraw @p {\"text\":\"" + line.replace("\"", "\\\"") + "\"}");
		}
	}

	private static void checkTagsApplied(Minecraft client) {
		List<CaptureRecord> records = readLog(client);

		if (records.size() != 7) {
			fail("expected 7 records after re-opening the shop chest, got " + records.size());
			return;
		}

		// The untagged past: every record written before EMC said anything carries neither tag,
		// which is the "absent header leaves server null" half of 2.3's Done-when.
		for (int i = 0; i < 6; i++) {
			expect("record " + (i + 1) + " server (nothing had named one yet)", null, records.get(i).server());
			expect("record " + (i + 1) + " residence (no /res info yet)", null, records.get(i).res());
		}

		CaptureRecord record = records.get(6);
		expect("server read from the tab header", EXPECTED_SERVER, record.server());

		if (record.res() == null) {
			fail("the /res info block did not tag the capture");
			return;
		}

		expect("residence name", RES_NAME, record.res().name());
		expect("residence owner", SIGN_OWNER, record.res().owner());
		expect("residence address", 5496, record.res().address());

		// The config written at case 86 reached the capture path: these signs are the player's, so
		// no record calls them foreign. (Case 13 is the positive half — take the account away and
		// the behaviour changes.)
		for (CaptureRecord written : records) {
			if (written.parse().notes().stream().anyMatch(note -> note.contains("not one of your accounts"))) {
				fail("myAccounts includes " + SIGN_OWNER + " but a record still calls the sign foreign: "
						+ written.parse().notes());
			}
		}

		expectOneChatLine("Deepslate Lapis Lazuli Ore", "17 in stock");
		LOGGER.info("PROBE: case 8 record = {}", record);
	}

	// ------------------------------------------------------- cases 9 + the announcement

	/** Joining a world says what the mod is doing, so a forgotten switch cannot stay unnoticed. */
	private static void checkJoinAnnouncement() {
		List<String> chat = chatSinceLastCheck();

		if (chat.stream().noneMatch(line -> line.contains("recording is off"))) {
			fail("joining a world should announce the recording state, chat had " + chat);
		} else {
			LOGGER.info("PROBE: join announcement OK — {}", chat);
		}
	}

	private static void checkOffWritesNothing(Minecraft client) {
		List<CaptureRecord> records = readLog(client);
		List<String> chat = chatSinceLastCheck();
		long bytes = CaptureService.logBytes(client);

		if (records.size() != 7) {
			fail("re-opening a shop after /scribe off should add no record; expected 7, got " + records.size());
		}

		if (bytes != logBytesBeforeOff) {
			fail("the log grew from " + logBytesBeforeOff + " to " + bytes + " bytes while recording was off");
		}

		if (!chat.isEmpty()) {
			fail("recording is off, so the mod should say nothing: " + chat);
		}

		if (FAILURES.isEmpty()) {
			LOGGER.info("PROBE: case 9 OK — switched off, {} bytes of log unchanged and nothing said", bytes);
		}
	}

	/**
	 * {@code /scribe status} after a session's work: it must know it is off, how much it captured,
	 * where the files are, and that container confirmation has been teaching the dictionary.
	 */
	private static void checkStatusReadout(Minecraft client) {
		String readout = String.join(" | ", ScribeCommand.statusLines(client));
		LOGGER.info("PROBE: status — {}", readout);

		expectChat(readout, "recording OFF", "captures.jsonl", "KB", "learned name", "config.properties");

		if (readout.contains("nothing learned yet")) {
			fail("seven container-confirmed captures should have taught the dictionary: " + readout);
		}

		if (FAILURES.isEmpty()) {
			LOGGER.info("PROBE: status readout OK");
		}
	}

	// ---------------------------------------------------------------- case 10: the exports (3.1)

	/**
	 * The export path in a real client: the log the other nine cases wrote becomes the file EMC
	 * Shopkeeper imports. The numbers are the whole point — the shop captured twice (cases 2 and 8,
	 * the second time with a server tag the first one lacked) must be <b>one</b> row of 17, and the
	 * barrel two signs share must give each sign its own item's stock rather than the barrel's total.
	 */
	private static void checkExport(Minecraft client) {
		List<String> said = ExportService.export(client);
		LOGGER.info("PROBE: export — {}", String.join(" | ", said));

		Path inventory = ExportService.inventoryFile(client);
		Path full = ExportService.fullFile(client);
		Path unresolved = ExportService.unresolvedFile(client);

		for (Path file : List.of(inventory, full, unresolved)) {
			if (!Files.exists(file)) {
				fail("the export did not write " + file);
				return;
			}
		}

		try {
			List<String> rows = Files.readAllLines(inventory, StandardCharsets.UTF_8);

			expect("the CSV header is Shopkeeper's", String.join(",", ShopkeeperCsv.HEADERS), rows.get(0));
			expect("one row per shop, the twice-captured shop counted once", 7, rows.size());

			expectRow(rows, "Deepslate Lapis Lazuli Ore", 17, 1, 10000);
			expectRow(rows, "Lime Glazed Terracotta", 64, 64, 128);
			expectRow(rows, "Cobblestone", 12, 16, 4);
			expectRow(rows, "Deepslate Tiles", 32, 64, 64);
			expectRow(rows, "Stone", 20, 64, 8);
			expectRow(rows, planksItem(client), 30, 64, 16);

			expect("every capture is in the full CSV", readLog(client).size() + 1,
					Files.readAllLines(full, StandardCharsets.UTF_8).size());

			String sidecar = Files.readString(unresolved, StandardCharsets.UTF_8);

			if (!sidecar.contains("Nothing to fix")) {
				fail("every shop resolved from its container, so the sidecar should say so: " + sidecar);
			}
		} catch (IOException e) {
			fail("could not read the export files: " + e);
		}

		// The file is a point-in-time inventory, so it has to say which point in time. Every
		// capture here happened in this client session, so the default scope covers the lot and the
		// export must say so rather than leaving the reader to assume it.
		expectChat(String.join(" ", said), ExportService.INVENTORY_FILE, "6 items", "6 shop signs",
				"The file covers everything captured since Minecraft started");

		// And the explicit wider form writes the same shops with a different sentence.
		String all = String.join(" ", ExportService.export(client, ExportScope.everything()));
		expectChat(all, "The file covers every capture in the log");

		if (FAILURES.isEmpty()) {
			LOGGER.info("PROBE: case 10 OK — {} exports six shops with the right stock and prices",
					ExportService.INVENTORY_FILE);
		}
	}

	/**
	 * {@return the name the planks sign resolves to under whatever catalog this run has} "Oak Plank"
	 * with EMC Shopkeeper's {@code items.xml} loaded (`-Pcatalog=…`), "Oak Planks" without it. Asked
	 * of the mod's own canonicaliser rather than hard-coded, so the probe states the rule instead of
	 * one catalog's answer.
	 */
	private static String planksItem(Minecraft client) {
		return ResolverService.canonicalNames(client).apply(PLANKS_SIGN_TEXT);
	}

	/** Checks one CSV row's first five cells — the ones Shopkeeper reads (item names hold no commas). */
	private static void expectRow(List<String> rows, String item, long quantity, int lotSize, long price) {
		for (String row : rows) {
			String[] cells = row.split(",");

			if (cells.length > 4 && cells[0].equals(item)) {
				expect(item + " quantity", quantity, Long.parseLong(cells[1]));
				expect(item + " lot size", lotSize, Integer.parseInt(cells[3]));
				expect(item + " price per lot", price, Long.parseLong(cells[4]));
				return;
			}
		}

		fail("no row for " + item + " in the inventory CSV");
	}

	/**
	 * One capture, one line — and every fragment must be in it, because the point of the line is
	 * that the owner can check the capture at a glance without opening a file.
	 */
	private static void expectOneChatLine(String... fragments) {
		List<String> chat = chatSinceLastCheck();

		if (chat.size() != 1) {
			fail("a capture should produce exactly one chat line, got " + chat);
			return;
		}

		expectChat(chat.get(0), fragments);
	}

	private static void expectChat(String line, String... fragments) {
		for (String fragment : fragments) {
			if (!line.contains(fragment)) {
				fail("the chat line should mention `" + fragment + "`: " + line);
			}
		}
	}

	/** The container's own contents are the most reliable resolver there is (§1 step 5). */
	private static void expectConfirmed(CaptureRecord record, String item) {
		if (record.resolve() == null) {
			fail("no resolution on the record for " + record.parse().itemText());
			return;
		}

		expect("resolution status for " + record.parse().itemText(), "CONFIRMED", record.resolve().status());
		expect("resolved item", item, record.resolve().item());
	}

	/** {@return record {@code n} once the log holds exactly that many, or null after failing} */
	private static CaptureRecord recordNumber(Minecraft client, int count, String what) {
		List<CaptureRecord> records = readLog(client);

		if (records.size() != count) {
			fail("expected " + count + " records after " + what + ", got " + records.size());
			return null;
		}

		return records.get(count - 1);
	}

	// ---------------------------------------------------------------- driving the client

	/** Queues a command onto the integrated server's thread (moving the player between scenes). */
	private static void serverCommand(Minecraft client, String command) {
		MinecraftServer server = client.getSingleplayerServer();

		if (server == null) {
			fail("no integrated server for: " + command);
			return;
		}

		server.execute(() -> run(server, command));
	}

	/**
	 * Opens a container the way a player would: the same client-side interaction call a right-click
	 * makes, so the capture path under test is entered exactly as it is in real use.
	 */
	private static void open(Minecraft client, BlockPos pos) {
		if (client.player == null || client.gameMode == null) {
			fail("no player to open " + pos.toShortString());
			return;
		}

		BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.SOUTH, pos, false);
		client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit);
		LOGGER.info("PROBE: opened the container at {}", pos.toShortString());
	}

	private static void close(Minecraft client) {
		if (client.gui.screen() == null) {
			fail("no container screen was open — the interaction did not open anything");
			return;
		}

		LOGGER.info("PROBE: closing {}", client.gui.screen().getClass().getSimpleName());

		if (client.player != null) {
			client.player.closeContainer();
		}
	}

	// ---------------------------------------------------------------- case 11: a resize mid-screen

	/**
	 * Lays the open container screen out again, exactly as Minecraft does when the window is resized,
	 * put into fullscreen, or dragged to another monitor.
	 *
	 * <p>This is the one client event that used to make a capture disappear without a word: Fabric
	 * rebuilds a screen's event list on every layout pass, so the mod's tick and close listeners were
	 * silently dropped and the close that followed was never seen (2026-07-28 review, F1). Nothing
	 * about the scene looks wrong afterwards, which is exactly why it needs a case of its own.
	 */
	private static void resizeOpenScreen(Minecraft client) {
		if (client.gui.screen() == null) {
			fail("no container screen was open to resize");
			return;
		}

		client.gui.screen().resize(client.getWindow().getGuiScaledWidth(),
				client.getWindow().getGuiScaledHeight());
		LOGGER.info("PROBE: laid the open container screen out again (the resize path)");
	}

	private static void checkCaptureSurvivedResize(Minecraft client) {
		List<CaptureRecord> records = readLog(client);
		List<String> chat = chatSinceLastCheck();

		if (records.size() != recordsBeforeResize + 1) {
			fail("a resize with the container open cost the capture: expected "
					+ (recordsBeforeResize + 1) + " records, got " + records.size());
			return;
		}

		if (chat.size() != 1) {
			fail("one capture should say one line; after the resize the mod said " + chat);
			return;
		}

		CaptureRecord captured = records.get(records.size() - 1);
		expect("the record after a resize is the shop chest",
				SHOP_CHEST.getX() + ", " + SHOP_CHEST.getY() + ", " + SHOP_CHEST.getZ(),
				shortString(captured.container().pos()));

		if (FAILURES.isEmpty()) {
			LOGGER.info("PROBE: case 11 OK — the screen was laid out again mid-capture and the record"
					+ " still arrived: {}", chat.get(0));
		}
	}

	// ---------------------------------------------------------------- case 12: the hopper shop (4.5)

	/**
	 * The half that fails loudest without 4.5: before the container set was widened, the mod could not
	 * see the hopper below the sign, so it linked the sign to the barrel it hangs on and wrote a
	 * record full of the barrel's contents — 64 dirt filed as a diamond shop's stock.
	 */
	private static void checkHopperShopBarrelIgnored(Minecraft client) {
		List<CaptureRecord> records = readLog(client);
		List<String> chat = chatSinceLastCheck();

		if (records.size() != recordsBeforeHopperShop) {
			fail("the sign's container is the HOPPER below it, not the barrel it hangs on (D-30), so"
					+ " opening the barrel should record nothing; expected " + recordsBeforeHopperShop
					+ " records, got " + records.size());
			return;
		}

		if (!chat.isEmpty()) {
			fail("nothing was recorded, so nothing should have been said: " + chat);
			return;
		}

		LOGGER.info("PROBE: case 12a OK — the barrel recorded nothing; the sign sells from the hopper below");
	}

	private static void checkHopperShopCaptured(Minecraft client) {
		List<CaptureRecord> records = readLog(client);

		if (records.size() != recordsBeforeHopperShop + 1) {
			fail("opening the hopper the sign sells from should record one shop; expected "
					+ (recordsBeforeHopperShop + 1) + " records, got " + records.size());
			return;
		}

		CaptureRecord record = records.get(records.size() - 1);

		expect("hopper sign item text", HOPPER_ITEM_TEXT, record.parse().itemText());
		expect("the container is the hopper", HOPPER_SHOP.toShortString(), shortString(record.container().pos()));
		expect("hopper block type", "minecraft:hopper", record.container().type());
		expect("a hopper has five slots", 5, record.container().slots());
		expect("hopper stock", HOPPER_STOCK, record.container().contents().get(0).count());

		// The flags are computed from the container outwards, so a container that IS a hopper must
		// not confuse them: nothing feeds this one and nothing drains it (D-30's overlap note).
		expect("nothing feeds the hopper", false, record.container().feeder());
		expect("nothing drains the hopper", false, record.container().drain());

		// Two containers qualified — the hopper below and the barrel attached — so the priority rule
		// had to choose, which is exactly what the tie flag is for (D-17).
		expect("priority tie flagged", true, record.linkAmbiguous());

		if (record.parse().notes().stream().noneMatch(note -> note.contains("below the sign"))) {
			fail("the winning tier should be named in the notes: " + record.parse().notes());
		}

		if (record.parse().notes().stream().noneMatch(note -> note.contains("the sign hangs on"))) {
			fail("the beaten barrel should be named in the notes: " + record.parse().notes());
		}

		expectConfirmed(record, HOPPER_ITEM_TEXT);
		expectOneChatLine(HOPPER_ITEM_TEXT, "buy 100r", HOPPER_STOCK + " in stock", "two containers qualified");
		LOGGER.info("PROBE: case 12b record = {}", record);
	}

	// ------------------------------------------------- case 13: somebody else's shop (4.6 / D-36)

	/**
	 * The case the ownership filter exists for. On 2026-08-12 the owner opened a shop barrel on a
	 * residence whose <b>preview flag</b> lets visitors open its containers, and the mod wrote the
	 * lot down: another player's item, price and 255 in stock. Recording was working perfectly; it
	 * was recording the wrong person's shop.
	 *
	 * <p>So: not one byte written, and one grey line naming whose shop it was — because a container
	 * that opens, holds a working shop and produces nothing must not look like a mod that has
	 * quietly broken.
	 */
	private static void checkForeignShopNotRecorded(Minecraft client) {
		List<CaptureRecord> records = readLog(client);
		List<String> chat = chatSinceLastCheck();
		long bytes = CaptureService.logBytes(client);

		if (records.size() != recordsBeforeForeign) {
			fail("a shop sign owned by another account must not be recorded (D-36); expected "
					+ recordsBeforeForeign + " records, got " + records.size());
			return;
		}

		if (bytes != logBytesBeforeForeign) {
			fail("the log grew from " + logBytesBeforeForeign + " to " + bytes
					+ " bytes over a shop that should not have been recorded");
			return;
		}

		if (chat.size() != 1) {
			fail("refusing a shop should say so exactly once, got " + chat);
			return;
		}

		expectChat(chat.get(0), "Not recorded", SIGN_OWNER, "only records your own");
		LOGGER.info("PROBE: case 13 OK — somebody else's shop wrote nothing and said why: {}", chat.get(0));
	}

	private static List<CaptureRecord> readLog(Minecraft client) {
		Path file = CaptureService.logFile(client);

		if (!Files.exists(file)) {
			fail("no capture log at " + file);
			return List.of();
		}

		try {
			CaptureLog.ReadResult result = new CaptureLog(file).read();

			if (!result.unreadableLines().isEmpty()) {
				fail("the log has unreadable lines: " + result.unreadableLines());
			}

			return result.records();
		} catch (IOException e) {
			fail("could not read " + file + ": " + e);
			return List.of();
		}
	}

	// ---------------------------------------------------------------- reporting

	private static void expect(String what, Object expected, Object actual) {
		if (!String.valueOf(expected).equals(String.valueOf(actual))) {
			fail(what + ": expected " + expected + ", got " + actual);
		}
	}

	private static void fail(String message) {
		FAILURES.add(message);
		LOGGER.error("PROBE: FAIL — {}", message);
	}

	// ---------------------------------------------------------------- case 14: the area scan

	private static void buildScanScene(Minecraft client) {
		serverCommand(client, "fill 58 -61 20 82 -61 40 minecraft:stone");
		serverCommand(client, "fill 58 -60 20 82 -50 40 minecraft:air");
		serverCommand(client, "setblock " + SCAN_CORNER.getX() + " " + (SCAN_CORNER.getY() - 1) + " " + SCAN_CORNER.getZ()
				+ " minecraft:stone");
		placeScanSign(client, SCAN_NEAR, SIGN_OWNER, "Scan Near");
		placeScanSign(client, SCAN_CORNER, SIGN_OWNER, "Scan Corner");
		placeScanSign(client, SCAN_FOREIGN, SCAN_STRANGER, "Scan Foreign");
		placeScanSign(client, SCAN_TOO_FAR, SIGN_OWNER, "Scan Too Far");
		placeScanSign(client, SCAN_STREET, SIGN_OWNER, "Scan Street");
		placeScanSign(client, SCAN_NEIGHBOUR, SCAN_STRANGER, "Scan Neighbour");
		serverCommand(client, "setblock " + coords(SCAN_CHOOSE) + " minecraft:oak_sign");
		serverCommand(client, "data modify block " + coords(SCAN_CHOOSE) + " front_text.messages set value "
				+ "[{text:\"" + SCAN_STRANGER + "\"},{text:\"1\"},{text:\"\",extra:[{text:\"B 500\",color:\"green\"}]},"
				+ "{text:\"" + CHOOSE_TEXT + "\"}]");
		serverCommand(client, "setblock " + coords(SCAN_NOT_SHOP) + " minecraft:oak_sign");
		serverCommand(client, "data modify block " + coords(SCAN_NOT_SHOP) + " front_text.messages set value "
				+ "[{text:\"Welcome\"},{text:\"to\"},{text:\"my\"},{text:\"house\"}]");
	}

	private static void placeScanSign(Minecraft client, BlockPos pos, String owner, String item) {
		serverCommand(client, "setblock " + coords(pos) + " minecraft:oak_sign");
		serverCommand(client, "data modify block " + coords(pos) + " front_text.messages set value "
				+ "[{text:\"" + owner + "\"},{text:\"64\"},{text:\"\",extra:[{text:\"B 128\",color:\"green\"}]},"
				+ "{text:\"" + item + "\"}]");
	}

	private static List<CaptureRecord> scanRecords(Minecraft client) {
		return readLog(client).stream().filter(record -> record.mode() == CaptureRecord.Mode.SCAN).toList();
	}

	/** {@return the export's view of the signs: a sign tagged after it was read has two lines in the log} */
	private static List<CaptureRecord> scannedSigns(Minecraft client) {
		return ScanCsv.select(scanRecords(client), null);
	}

	private static CaptureRecord scannedSign(Minecraft client, String item) {
		return scannedSigns(client).stream().filter(record -> item.equals(record.parse().itemText())).findFirst().orElse(null);
	}

	private static void expectTag(Minecraft client, String item, Integer address) {
		CaptureRecord record = scannedSign(client, item);
		Integer found = record == null || record.res() == null ? null : record.res().address();

		if (record == null || !java.util.Objects.equals(address, found)) {
			fail(item + " should carry address " + address + ", found " + record);
		}
	}

	private static void expectScanned(Minecraft client, String... items) {
		List<String> found = scannedSigns(client).stream().map(record -> record.parse().itemText()).sorted().toList();
		List<String> expected = Stream.of(items).sorted().toList();

		if (!found.equals(expected)) {
			fail("expected the scan to have recorded " + expected + ", found " + found);
		}
	}

	private static void checkNoScanNoRecords(Minecraft client) {
		if (readLog(client).size() != recordsBeforeScan) {
			fail("no scan is running, but standing among the signs changed the log");
		} else {
			LOGGER.info("PROBE: case 14a OK — no scan running, nothing recorded");
		}
	}

	/** This world is not {@code minecraft:town}, so the grid must not apply, even on a real plot's coordinates. */
	private static void checkWrongDimensionReadsNothing(Minecraft client) {
		List<String> chat = chatSinceLastCheck();

		expectScanned(client);

		if (chat.stream().noneMatch(line -> line.contains("not on a known town plot"))) {
			fail("the scan did not say it was reading nothing here: " + chat);
		}

		LOGGER.info("PROBE: case 14b OK — outside the town dimension the same coordinates read nothing");
	}

	private static void checkScanReadsOnlyTheCubeOnThisPlot(Minecraft client) {
		expectScanned(client, "Scan Near", "Scan Corner", "Scan Foreign", CHOOSE_TEXT);
		List<CaptureRecord> records = scanRecords(client);
		String scanId = records.get(0).scanId();

		for (CaptureRecord record : records) {
			boolean choose = record.parse().kind() == com.github.polymertim.emcshopscribe.core.ParsedSign.Kind.CHOOSE;

			if (record.container() != null || (record.resolve() == null) != choose || scanId == null
					|| !scanId.equals(record.scanId()) || !EXPECTED_SERVER.equals(record.server())) {
				fail("a scan record should be sign-only, resolved unless CHOOSE, tagged smp5 and in one scan: " + record);
			}

			// The /res info still cached was read on the street at x=3, so it belongs to no plot.
			if (record.res() != null) {
				fail("a residence shown elsewhere was stamped on a scanned sign: " + record);
			}
		}

		String status = String.join(" | ", ScribeCommand.statusLines(client));
		expectChat(status, "Area scan ON", "4 shop signs recorded", "1 other sign ignored");

		if (OVERLAY.stream().noneMatch(line -> line.contains("scan: 4 shop signs"))) {
			fail("the running count should show above the hotbar: " + OVERLAY);
		}

		if (chatSinceLastCheck().stream().anyMatch(line -> line.contains("shop sign"))) {
			fail("the running count should stay out of chat");
		}

		LOGGER.info("PROBE: case 14c OK — corner of the cube read, 7 away not, street and neighbour not, not-a-shop not, CHOOSE yes");
	}

	private static void checkTagAppliesOnThisPlot(Minecraft client) {
		expectScanned(client, "Scan Near", "Scan Corner", "Scan Foreign", "Scan Tagged", CHOOSE_TEXT);

		for (String item : List.of("Scan Near", "Scan Corner", "Scan Foreign", "Scan Tagged", CHOOSE_TEXT)) {
			expectTag(client, item, 5496);
		}

		List<String> chat = chatSinceLastCheck();

		if (chat.stream().noneMatch(line -> line.contains("tagged " + RES_NAME) && line.contains("4 earlier"))) {
			fail("the scan should say the tag reached the signs read earlier: " + chat);
		}

		LOGGER.info("PROBE: case 14d OK — /res info tags later signs and earlier ones, and each sign counts once");
	}

	private static void checkStreetReadsNothing(Minecraft client) {
		List<String> chat = chatSinceLastCheck();

		expectScanned(client, "Scan Near", "Scan Corner", "Scan Foreign", "Scan Tagged", CHOOSE_TEXT);

		if (chat.stream().noneMatch(line -> line.contains("not on a known town plot"))) {
			fail("the scan did not say so on stepping into the street: " + chat);
		}

		LOGGER.info("PROBE: case 14e OK — standing in the street reads nothing, though both plots are in reach");
	}

	private static void checkNeighbouringPlotIsItsOwnPlace(Minecraft client) {
		expectScanned(client, "Scan Near", "Scan Corner", "Scan Foreign", "Scan Tagged", CHOOSE_TEXT, "Scan Neighbour");
		expectTag(client, "Scan Neighbour", null);
		List<String> chat = chatSinceLastCheck();

		if (chat.stream().noneMatch(line -> line.contains("Run /res info"))) {
			fail("a plot with no tag yet should ask for one: " + chat);
		}

		LOGGER.info("PROBE: case 14f OK — on the next plot its sign is read, and the old tag does not follow");
	}

	private static void checkTagReachesBackOnThisPlotOnly(Minecraft client) {
		expectTag(client, "Scan Neighbour", 5588);
		expectTag(client, "Scan Near", 5496);
		CaptureRecord neighbour = scannedSign(client, "Scan Neighbour");

		if (neighbour == null || neighbour.res() == null || !"ProbeNeighbour-1".equals(neighbour.res().name())) {
			fail("a sub-zone's /res info should tag the plot with its residence, ProbeNeighbour-1: " + neighbour);
		}

		LOGGER.info("PROBE: case 14j OK — /res info on the next plot tags its earlier sign, only that plot's, by residence not sub-zone");
	}

	private static void checkPlotKeepsItsTag(Minecraft client) {
		expectTag(client, "Scan Return", 5496);
		expectTag(client, "Scan Neighbour", 5588);
		List<String> chat = chatSinceLastCheck();

		if (chat.stream().noneMatch(line -> line.contains("reading " + RES_NAME))) {
			fail("returning to a plot should name it rather than ask again: " + chat);
		}

		LOGGER.info("PROBE: case 14k OK — back on the first plot its tag still applies, without another /res info");
	}

	/** The game's names stand behind any catalog, so these resolve with or without {@code -Pcatalog}. */
	private static void checkGameNames(Minecraft client) {
		var resolver = ResolverService.forClient(client);
		var exact = resolver.resolve("Diamond Sword", List.of());
		var abbreviated = resolver.resolve("Golden Chestplt", List.of());
		int failuresBefore = FAILURES.size();

		if (exact.item() == null || !exact.item().contains("Sword")) {
			fail("the game's own names should name a Diamond Sword: " + exact);
		}

		if (abbreviated.item() == null || !abbreviated.item().contains("Chestplate")) {
			fail("the game's own names should work out a Golden Chestplt: " + abbreviated);
		}

		var names = ResolverService.itemNames(client).of(new CaptureRecord(java.time.Instant.now(), CaptureRecord.Mode.SCAN,
				SIGN_OWNER, "minecraft:town", EXPECTED_SERVER, null,
				new CaptureRecord.SignSnapshot(new com.github.polymertim.emcshopscribe.core.Position(1, 1, 1), "minecraft:oak_sign", null,
						List.of(SCAN_STRANGER, "1", "B 5", "Golden Chestplt"), null, List.of("", "", "", "")),
				new com.github.polymertim.emcshopscribe.core.ParsedSign(com.github.polymertim.emcshopscribe.core.ParsedSign.Kind.SHOP,
						SCAN_STRANGER, 1, com.github.polymertim.emcshopscribe.core.Price.of(5), null, "Golden Chestplt", List.of()),
				null, null, false, null));

		if (!"minecraft:golden_chestplate".equals(names.minecraftId()) || !"Golden Chestplate".equals(names.minecraftName())) {
			fail("the export should give a Golden Chestplt its Minecraft name and id: " + names);
		}

		if (FAILURES.size() == failuresBefore) {
			LOGGER.info("PROBE: case 14l OK — the game's own names resolve {} and {}, and the export gives it id {}",
					exact.item(), abbreviated.item(), names.minecraftId());
		}
	}

	private static void checkScanExport(Minecraft client) {
		List<String> lines = ExportService.export(client);
		expectChat(String.join(" | ", lines), "7 scanned shop signs", ExportService.SCAN_FILE);

		try {
			String scanned = Files.readString(ExportService.scanFile(client));
			String inventory = Files.readString(ExportService.inventoryFile(client));
			String unresolved = Files.readString(ExportService.unresolvedFile(client));
			String all = Files.readString(ExportService.fullFile(client));

			if (scanned.lines().count() != 8 || !scanned.contains(SCAN_STRANGER) || !scanned.contains("ProbeNeighbour-1,")) {
				fail(ExportService.SCAN_FILE + " should list the seven signs once each, a stranger's included:\n" + scanned);
			}

			if (!scanned.startsWith(String.join(",", ScanCsv.HEADERS)) || !scanned.contains(",CHOOSE," + CHOOSE_TEXT + ",")) {
				fail(ExportService.SCAN_FILE + " should carry the name columns and a row for the CHOOSE sign:\n" + scanned);
			}

			if (inventory.contains("Scan ") || unresolved.contains("Scan ")) {
				fail("scan records leaked into the Shopkeeper inventory or its unresolved list");
			}

			if (!all.contains("Scan Tagged")) {
				fail(ExportService.FULL_FILE + " is every record, scans included");
			}

			LOGGER.info("PROBE: case 14g OK — scans go to their own file and stay out of the inventory");
		} catch (IOException e) {
			fail("could not read the export files back: " + e);
		}
	}

	private static void checkStoppedScanWritesNothing(Minecraft client) {
		if (CaptureService.logBytes(client) != logBytesBeforeScanStop) {
			fail("the log changed after the scan was stopped");
		} else {
			LOGGER.info("PROBE: case 14h OK — stopped means stopped, with a new sign in reach");
		}
	}

	/**
	 * An EMC server hop fires JOIN on a connection that never disconnected (D-50), so firing the real
	 * event is the hop as this mod sees it.
	 */
	private static void arriveOnAnotherServer(Minecraft client) {
		String dim = client.level.dimension().identifier().toString();

		if (!AreaScanner.isOn() || scanRecords(client).stream().noneMatch(record -> "Scan After Stop".equals(record.parse().itemText()))
				|| ResidenceWatcher.current(dim) == null) {
			fail("case 14i needs a live scan and a residence in hand before the hop");
		}

		chatSinceLastCheck();
		ClientPlayConnectionEvents.JOIN.invoker().onPlayReady(client.getConnection(), ClientPlayNetworking.getSender(), client);
		logBytesAfterArrival = CaptureService.logBytes(client);
	}

	private static void checkArrivalEndedTheScan(Minecraft client) {
		List<String> chat = chatSinceLastCheck();
		int failuresBefore = FAILURES.size();

		if (AreaScanner.isOn()) {
			fail("the scan followed the player onto the next server");
		}

		if (CaptureService.logBytes(client) != logBytesAfterArrival) {
			fail("the log changed after arriving on another server");
		}

		if (ResidenceWatcher.current(client.level.dimension().identifier().toString()) != null) {
			fail("the last server's residence was carried onto this one");
		}

		if (chat.stream().noneMatch(line -> line.contains("stopped when you left"))) {
			fail("the scan ended without saying so: " + chat);
		}

		if (FAILURES.size() == failuresBefore) {
			LOGGER.info("PROBE: case 14i OK — a hop ends the scan, says so, and leaves no residence behind");
		}
	}

	private static void finish(Minecraft client) {
		if (FAILURES.isEmpty()) {
			LOGGER.info("PROBE: ===== PASS — all fourteen cases behaved"
					+ " =====");
		} else {
			LOGGER.error("PROBE: ===== FAIL — {} problem(s) =====", FAILURES.size());
			FAILURES.forEach(failure -> LOGGER.error("PROBE:   - {}", failure));
		}

		client.stop();
	}

	private static String shortString(com.github.polymertim.emcshopscribe.core.Position pos) {
		return pos == null ? "null" : pos.x() + ", " + pos.y() + ", " + pos.z();
	}

	private static void run(MinecraftServer server, String command) {
		LOGGER.info("PROBE: /{}", command);
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
	}

	private static String coords(BlockPos pos) {
		return pos.getX() + " " + pos.getY() + " " + pos.getZ();
	}
}
