package com.github.polymertim.emcshopscribe.mod.dev;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.FileUtil;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A dev-only probe that answers two questions the sign reader depends on, and answers
 * them by observation rather than from 1.20-era memory (see docs/ARCHITECTURE.md §Sign NBT):
 *
 * <ol>
 *   <li>what a 1.21.11 sign block entity's NBT actually looks like, and</li>
 *   <li>which {@code /data modify block … front_text.messages} spelling produces EMC-style
 *       coloured lines — the recipe every offline test in Phase 2 will use to fabricate signs.</li>
 * </ol>
 *
 * <p>It creates a throwaway flat creative world, builds two signs (one with NBT-component
 * messages, one with the old JSON-string spelling), logs the stored NBT plus the text the CLIENT
 * ends up holding, screenshots them, and stops the game. Run it with:
 *
 * <pre>gradlew runProbeClient</pre>
 *
 * <p><b>Dev-only.</b> Nothing here runs in a normal client: it is registered only when the system
 * property {@code emcscribe.probe} is true, and it refuses to act unless the world is a local
 * integrated server. It is the one place in the mod that issues commands, all of them to the
 * single-player dev server — the "never sends packets/commands" invariant (D-07) is about EMC,
 * and this code cannot reach EMC.
 */
public final class SignNbtProbe {
	private static final Logger LOGGER = LoggerFactory.getLogger("emcshopscribe-probe");

	/** Flat-world ground is at y=-61; -60 is the first air layer. */
	private static final BlockPos SIGN_A = new BlockPos(2, -60, 0);
	private static final BlockPos SIGN_B = new BlockPos(5, -60, 0);

	/**
	 * Spelling A — messages as native NBT text components (what 1.21.5+ is expected to want).
	 * Content replicates a real EMC shop sign: owner / lot 64 / "B 10K"(green) " : " "1K S"(red)
	 * / abbreviated item name (research/sign-ground-truth.md §E).
	 */
	private static final String MESSAGES_AS_NBT =
			"[{text:\"FierendenMDS\"},"
					+ "{text:\"64\"},"
					+ "{text:\"\",extra:[{text:\"B 10K\",color:\"green\"},{text:\" : \"},{text:\"1K S\",color:\"red\"}]},"
					+ "{text:\"Dpslt Lapis Ore\"}]";

	/** Spelling B — the 1.20-era form: each message a string containing JSON. */
	private static final String MESSAGES_AS_JSON_STRINGS =
			"['{\"text\":\"FierendenMDS\"}',"
					+ "'{\"text\":\"64\"}',"
					+ "'{\"text\":\"\",\"extra\":[{\"text\":\"B 10K\",\"color\":\"green\"},{\"text\":\" : \"},{\"text\":\"1K S\",\"color\":\"red\"}]}',"
					+ "'{\"text\":\"Dpslt Lapis Ore\"}']";

	/** Ticks to let the client settle before we create the world (it opens on the accessibility
	 * onboarding screen the first time a fresh run directory is used, so we do not wait for the
	 * title screen — we just start the world from wherever the client is). */
	private static final int STARTUP_TICKS = 100;

	private static int clientTicks;
	private static boolean worldRequested;
	private static boolean built;
	private static int clientTicksSinceBuild = -1;

	private SignNbtProbe() {
	}

	public static void register() {
		LOGGER.info("PROBE: armed (emcscribe.probe=true) — will create a throwaway world and stop the game when done.");
		ClientTickEvents.END_CLIENT_TICK.register(SignNbtProbe::onClientTick);
		ServerTickEvents.END_SERVER_TICK.register(SignNbtProbe::onServerTick);
	}

	// ---------------------------------------------------------------- world creation

	private static void onClientTick(Minecraft client) {
		if (!worldRequested) {
			if (++clientTicks == STARTUP_TICKS) {
				worldRequested = true;
				// Stops the accessibility onboarding screen coming back on later probe runs.
				client.options.onboardAccessibility = false;
				client.options.save();
				createWorld(client);
			}

			return;
		}

		if (!built || clientTicksSinceBuild < 0) {
			return;
		}

		clientTicksSinceBuild++;

		// The signs need a moment to arrive at the client and render before we look at them.
		if (clientTicksSinceBuild == 40) {
			// 26.2 made the HUD-hidden flag internal to Hud (a getter, a private setter, and the F1
			// keybind), so the screenshot below now includes the hotbar. Cosmetic only, and this probe
			// answered its question — the sign NBT shape — long ago; faking a keypress to
			// tidy a picture would be more machinery than the picture is worth.
			dumpClientSide(client, SIGN_A, "A (NBT components)");
			dumpClientSide(client, SIGN_B, "B (JSON strings)");
		} else if (clientTicksSinceBuild == 60) {
			Screenshot.grab(client, false);
		} else if (clientTicksSinceBuild == 80) {
			LOGGER.info("PROBE: done — stopping the game.");
			client.stop();
		}
	}

	private static void createWorld(Minecraft client) {
		try {
			String name = FileUtil.findAvailableName(client.getLevelSource().getBaseDir(), "scribe-probe", "");
			// Reshaped by 26.2 — see the same block in CaptureProbe for what moved.
			LevelSettings levelInfo = new LevelSettings(
					name,
					GameType.CREATIVE,
					new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false),
					true,
					WorldDataConfiguration.DEFAULT);
			LOGGER.info("PROBE: creating flat creative world '{}'", name);
			client.createWorldOpenFlows()
					.createFreshLevel(name, levelInfo, WorldOptions.testWorldWithRandomSeed(), WorldPresets::createTestWorldDimensions,
							client.gui.screen());
		} catch (IOException e) {
			LOGGER.error("PROBE: could not create the probe world", e);
		}
	}

	// ---------------------------------------------------------------- the probe itself

	private static void onServerTick(MinecraftServer server) {
		if (built || server.getPlayerList().getPlayerCount() == 0) {
			return;
		}

		built = true;
		ServerLevel world = server.overworld();

		run(server, "gamerule doDaylightCycle false");
		run(server, "time set noon");
		run(server, "weather clear");

		placeSign(world, SIGN_A);
		placeSign(world, SIGN_B);

		run(server, "data modify block " + coords(SIGN_A) + " front_text.messages set value " + MESSAGES_AS_NBT);
		run(server, "data modify block " + coords(SIGN_B) + " front_text.messages set value " + MESSAGES_AS_JSON_STRINGS);

		dumpServerSide(server, world, SIGN_A, "A (NBT components)");
		dumpServerSide(server, world, SIGN_B, "B (JSON strings)");

		// Stand in front of the signs, facing them, so the screenshot shows the rendered text.
		run(server, "tp @p 3.5 -60 5 180 0");

		clientTicksSinceBuild = 0;
	}

	private static void placeSign(ServerLevel world, BlockPos pos) {
		// rotation 0 = the sign's front faces south (+Z), i.e. readable from where we stand.
		world.setBlockAndUpdate(pos, Blocks.OAK_SIGN.defaultBlockState().setValue(BlockStateProperties.ROTATION_16, 0));
	}

	private static void run(MinecraftServer server, String command) {
		LOGGER.info("PROBE: /{}", command);
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
	}

	private static String coords(BlockPos pos) {
		return pos.getX() + " " + pos.getY() + " " + pos.getZ();
	}

	// ---------------------------------------------------------------- reporting

	private static void dumpServerSide(MinecraftServer server, ServerLevel world, BlockPos pos, String label) {
		if (!(world.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
			LOGGER.error("PROBE: sign {} is not a sign block entity — the command probably failed", label);
			return;
		}

		LOGGER.info("PROBE: sign {} SERVER NBT = {}", label, sign.saveWithoutMetadata(server.registryAccess()));
		report("SERVER " + label, sign);
	}

	private static void dumpClientSide(Minecraft client, BlockPos pos, String label) {
		if (client.level == null || !(client.level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
			LOGGER.error("PROBE: sign {} missing on the CLIENT", label);
			return;
		}

		LOGGER.info("PROBE: sign {} CLIENT NBT = {}", label, sign.saveWithoutMetadata(client.level.registryAccess()));
		report("CLIENT " + label, sign);
	}

	/** Exactly what the Phase 2 reader will do: flatten to plain lines plus (run, colour) pairs. */
	private static void report(String label, SignBlockEntity sign) {
		List<Component> messages = sign.getText(SignTextSlot.FRONT).getMessages(false);

		for (int i = 0; i < messages.size(); i++) {
			LOGGER.info("PROBE: {} line {} plain=\"{}\" runs={}", label, i + 1, messages.get(i).getString(),
					styledRuns(messages.get(i)));
		}
	}

	private static List<String> styledRuns(Component text) {
		List<String> runs = new ArrayList<>();
		text.visit((FormattedText.StyledContentConsumer<Object>) (style, string) -> {
			runs.add("\"" + string + "\"" + colorOf(style));
			return Optional.empty();
		}, Style.EMPTY);
		return runs;
	}

	private static String colorOf(Style style) {
		return style.getColor() == null ? "(no colour)" : "(" + style.getColor().serialize() + ")";
	}
}
