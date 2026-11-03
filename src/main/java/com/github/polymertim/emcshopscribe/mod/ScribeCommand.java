package com.github.polymertim.emcshopscribe.mod;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.github.polymertim.emcshopscribe.core.ExportScope;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * The recording switch: {@code /scribe on}, {@code /scribe off}, {@code /scribe status},
 * {@code /scribe export} (plus {@code export all} and {@code export days [N]}), {@code /scribe
 * reload}, and the area scan's {@code /scribe scan on} and {@code off} (D-47).
 *
 * <p>A <b>client</b> command — it is handled inside this client and never reaches a server, so the
 * "sends nothing" invariant (D-07) holds even while typing it on EMC.
 *
 * <p><b>Why the command surface is this small.</b> Everything here earns its place by letting the
 * player check what the mod is doing rather than take it on trust: {@code reload}, so the settings
 * file can be edited without restarting; and a status readout carrying the two tags a record picks
 * up — the sub-server and the last-seen residence — because a tag the owner cannot see is a tag
 * they cannot check. The rest of being visible while switched on is deliberately not a command at
 * all: a chat line per capture, and the recording state announced on every world or server join.
 */
public final class ScribeCommand {

	private ScribeCommand() {
	}

	public static void register() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
				ClientCommands.literal("scribe")
						.then(ClientCommands.literal("on").executes(context -> switchTo(context.getSource(), true)))
						.then(ClientCommands.literal("off").executes(context -> switchTo(context.getSource(), false)))
						.then(ClientCommands.literal("status").executes(context -> status(context.getSource())))
						.then(ClientCommands.literal("scan")
								.then(ClientCommands.literal("on").executes(context -> say(context.getSource(),
										AreaScanner.start(Minecraft.getInstance()))))
								.then(ClientCommands.literal("off").executes(context -> say(context.getSource(),
										AreaScanner.stop()))))
						.then(ClientCommands.literal("export")
								// Bare: this stocktaking session (D-32). The two wider forms are
								// deliberately extra words to type — the default is what you want.
								.executes(context -> export(context.getSource(), null))
								.then(ClientCommands.literal("all")
										.executes(context -> export(context.getSource(), ExportScope.everything())))
								.then(ClientCommands.literal("days")
										.executes(context -> exportDays(context.getSource(), null))
										.then(ClientCommands.argument("days", IntegerArgumentType.integer(1))
												.executes(context -> exportDays(context.getSource(),
														IntegerArgumentType.getInteger(context, "days"))))))
						.then(ClientCommands.literal("reload").executes(context -> reload(context.getSource())))
						.executes(context -> status(context.getSource()))));
	}

	private static int switchTo(FabricClientCommandSource source, boolean recording) {
		boolean changed = RecordingState.set(recording);

		if (recording && changed) {
			RecordingState.resetCaptures();
			// Switching on is the deliberate act that earns a settings file: until then the mod has
			// written nothing at all, which is what makes "off means off" checkable (D-13/D-14).
			ConfigService.ensureFile(Minecraft.getInstance());
		}

		source.sendFeedback(Component.literal(recording
				? "EMC Shop Scribe is now RECORDING — open your shop containers to capture them."
				: "EMC Shop Scribe has stopped recording."));

		// "Off" means off: someone who types /scribe off expects the mod to stop writing altogether.
		if (!recording && AreaScanner.isOn()) {
			source.sendFeedback(Component.literal(AreaScanner.stop()));
		}

		return Command.SINGLE_SUCCESS;
	}

	private static int say(FabricClientCommandSource source, String line) {
		source.sendFeedback(Component.literal(line));
		return Command.SINGLE_SUCCESS;
	}

	private static int status(FabricClientCommandSource source) {
		Minecraft client = Minecraft.getInstance();
		boolean on = RecordingState.isOn();
		List<String> lines = statusLines(client);

		source.sendFeedback(Component.literal(lines.get(0)).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY));

		for (String line : lines.subList(1, lines.size())) {
			source.sendFeedback(Component.literal(line));
		}

		return Command.SINGLE_SUCCESS;
	}

	/**
	 * The whole readout: is it recording, how much has it captured, where the files are,
	 * and whether the two things that improve item names — the catalog and the learned dictionary —
	 * are actually loaded. Every line is something the owner can act on.
	 *
	 * <p>Returned as text rather than sent straight to chat so the dev capture probe can read it;
	 * the readout is one of the few things in this mod with no other way to check it.
	 */
	public static List<String> statusLines(Minecraft client) {
		ConfigService.ensureFile(client);
		ResolverService.ensureLoaded(client);

		List<String> lines = new ArrayList<>();

		if (RecordingState.isOn()) {
			lines.add("EMC Shop Scribe: recording ON — " + RecordingState.captures() + " captured this session.");
		} else {
			lines.add(AreaScanner.isOn()
					? "EMC Shop Scribe: recording OFF, but an area scan is running."
					: "EMC Shop Scribe: recording OFF. Nothing is being written.");
		}

		if (AreaScanner.isOn()) {
			lines.add(AreaScanner.statusLine());
		}

		lines.add("Tagging captures as: " + tags(client));
		lines.add("Log: " + CaptureService.logFile(client) + " (" + logSize(client) + ")");
		lines.add("Item names: " + catalogLine() + "; " + dictionaryLine());
		lines.add("Settings: " + ConfigService.configFile(client));
		return List.copyOf(lines);
	}

	/** Reads as a size, not as a number of bytes — "nothing captured yet" is the useful zero. */
	private static String logSize(Minecraft client) {
		long bytes = CaptureService.logBytes(client);

		if (bytes == 0) {
			return "nothing captured yet";
		}

		if (bytes < 1024) {
			return bytes + " bytes";
		}

		return bytes < 1024 * 1024
				? String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
				: String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024));
	}

	private static String catalogLine() {
		int size = ResolverService.catalogSize();

		return size > 0
				? String.format(Locale.ROOT, "catalog loaded (%,d items)", size)
				: "no catalog, so using the game's own item names";
	}

	/**
	 * Names the mod knows, and where they came from. The two are worth separating: the built-in
	 * dictionary ships with the mod and is the same for everyone, while the learned ones
	 * are this player's own confirmations — so "nothing learned yet" on a fresh install is normal
	 * rather than a sign that recording is not working.
	 */
	private static String dictionaryLine() {
		int learned = ResolverService.dictionarySize();
		int seed = ResolverService.seedSize();

		String own = learned == 0
				? "nothing learned yet"
				: String.format(Locale.ROOT, "%,d learned name%s", learned, learned == 1 ? "" : "s");

		return seed == 0 ? own : String.format(Locale.ROOT, "%s (+ %,d built in)", own, seed);
	}

	/**
	 * Writes the three export files and reads the result back to the player — how many
	 * items, how many shops, what it covered and what was left out. Available whether or not recording
	 * is on: exporting reads what has already been captured, and asking the owner to switch recording
	 * on first would be a rule with no reason behind it.
	 *
	 * @param scope null for the default — this stocktaking session (D-32)
	 */
	private static int export(FabricClientCommandSource source, ExportScope.Scope scope) {
		for (String line : ExportService.export(Minecraft.getInstance(), scope)) {
			source.sendFeedback(Component.literal(line));
		}

		return Command.SINGLE_SUCCESS;
	}

	/**
	 * {@code /scribe export days [N]} — the explicit wider window D-32 kept when it retired the age
	 * filter as the default. With no number it uses {@code export.stalenessDays} from the settings,
	 * which is what that setting now means: not "forget older shops", but "how far back
	 * {@code export days} reaches when you do not say".
	 */
	private static int exportDays(FabricClientCommandSource source, Integer days) {
		Minecraft client = Minecraft.getInstance();
		int window = days != null ? days : ConfigService.get(client).exportStalenessDays();

		return export(source, ExportScope.lastDays(window, Instant.now()));
	}

	private static int reload(FabricClientCommandSource source) {
		Minecraft client = Minecraft.getInstance();
		ConfigService.reload(client);
		ResolverService.reset();
		source.sendFeedback(Component.literal("EMC Shop Scribe re-read " + ConfigService.configFile(client)));
		return Command.SINGLE_SUCCESS;
	}

	/**
	 * The two tags a record carries besides its coordinates (§5) — shown because the owner can act
	 * on them: a blank residence means "run /res info", and a blank server means the mod could not
	 * read the tab-list header.
	 */
	private static String tags(Minecraft client) {
		String server = ServerWatcher.current(client);
		String dim = client.level == null ? null : client.level.dimension().identifier().toString();
		var residence = ResidenceWatcher.current(dim);

		return (server == null ? "server unknown" : "server " + server)
				+ ", " + (residence == null
						? "no residence yet (run /res info to tag captures with it)"
						: "residence " + residence.name() + " (address " + residence.address() + ")");
	}
}
