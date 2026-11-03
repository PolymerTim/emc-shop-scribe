package com.github.polymertim.emcshopscribe.mod;

import com.github.polymertim.emcshopscribe.mod.dev.CaptureProbe;
import com.github.polymertim.emcshopscribe.mod.dev.SignNbtProbe;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client entrypoint.
 *
 * <p>Design invariant for everything added here (stated to EMC staff, non-negotiable): this mod
 * never sends packets, commands, clicks or movement. It reads what the client already received
 * and writes local files.
 */
public class EmcShopScribeClient implements ClientModInitializer {
	public static final String MOD_ID = "emcshopscribe";
	private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitializeClient() {
		// Registering the hook is not the same as recording: the switch starts off and stays off
		// until the player asks for it (D-14/D-15), so a fresh launch writes nothing.
		// Touched here so this client session is timed from mod initialization rather than from
		// whenever something first asks the switch a question. The export's default range is "since
		// Minecraft started" (D-32), and that instant should be the game's, not an accident of which
		// event happened to load the class first.
		RecordingState.sessionStart();
		ScribeCommand.register();
		ContainerWatcher.register();
		// Mode 2, which like recording does nothing until the player switches it on (D-47).
		AreaScanner.register();
		// Passive listeners for the two tags a record carries besides its own coordinates: which
		// residence the player was last shown, and which EMC sub-server they are on (§5).
		ResidenceWatcher.register();
		// Says what it is doing: a line per capture, and its state on every join.
		ScribeFeedback.register();
		LOGGER.info("EMC Shop Scribe loaded — recording is off; /scribe on to start.");

		// Dev-only instrumentation, and the one part of this mod that does NOT observe: between them
		// the two probes issue commands, click blocks, create worlds and stop the game. They can only
		// ever do that to a throwaway single-player world they build themselves — but the invariant
		// above is what the mod's permission rests on, so it should be a property of the build rather
		// than a promise about a flag. `isDevelopmentEnvironment()` is true under `gradlew runClient`
		// and false in every built jar, so in a real install these two branches cannot be entered at
		// all, whatever system properties the game is launched with.
		if (!FabricLoader.getInstance().isDevelopmentEnvironment()) {
			return;
		}

		if (Boolean.getBoolean("emcscribe.probe")) {
			SignNbtProbe.register();
		}

		if (Boolean.getBoolean("emcscribe.captureProbe")) {
			CaptureProbe.register();
		}
	}
}
