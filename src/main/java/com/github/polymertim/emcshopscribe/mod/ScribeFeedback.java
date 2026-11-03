package com.github.polymertim.emcshopscribe.mod;

import java.util.function.Consumer;

import com.github.polymertim.emcshopscribe.core.CaptureRecord;
import com.github.polymertim.emcshopscribe.core.CaptureSummary;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Everything the mod says in chat: one line per capture, and its recording state on
 * every world or server join.
 *
 * <p>Why this exists at all: recording is off by default and the player switches it on for a
 * shop-keeping session (D-14), so the two ways it can quietly do the wrong thing are running when
 * the owner thinks it is off, and being off when they think it is running. A line per captured shop
 * answers the first — and doubles as proof the capture got the item, price and stock right, without
 * opening a file. The join announcement answers the second, and because recording survives an EMC
 * server hop (D-15) while the client process lives, every hop re-announces it.
 *
 * <p><b>Client-side display only.</b> Messages are pushed straight into this client's chat HUD;
 * nothing is sent anywhere, which keeps the D-07 invariant intact even while the mod is talking.
 */
public final class ScribeFeedback {

	private static final Component PREFIX = Component.literal("[Scribe] ").withStyle(ChatFormatting.DARK_AQUA);

	/**
	 * Ticks to wait after a join before announcing. EMC greets an arriving player with a screenful
	 * of its own messages; landing on top of that is how a notice gets missed.
	 */
	private static final int ANNOUNCE_DELAY_TICKS = 60;

	private static int announceIn = -1;

	private static Consumer<Component> sink = ScribeFeedback::toChatHud;
	private static Consumer<Component> overlaySink = ScribeFeedback::toOverlay;

	private ScribeFeedback() {
	}

	/**
	 * Sends this mod's chat somewhere other than the chat HUD. The only caller is the dev capture
	 * probe, which drives a real client but has no eyes to read the screen with; a two-line seam
	 * here is a better trade than widening access to the HUD's message list just to test it.
	 * Passing null restores the chat HUD.
	 */
	public static void redirect(Consumer<Component> replacement) {
		sink = replacement == null ? ScribeFeedback::toChatHud : replacement;
	}

	/** The same seam for the line above the hotbar. Passing null restores it. */
	public static void redirectOverlay(Consumer<Component> replacement) {
		overlaySink = replacement == null ? ScribeFeedback::toOverlay : replacement;
	}

	public static void register() {
		// Fires on every world load and every server hop — see the class note on D-15.
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> announceIn = ANNOUNCE_DELAY_TICKS);
		ClientTickEvents.END_CLIENT_TICK.register(ScribeFeedback::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> announceIn = -1);
	}

	/** One line per captured shop: the item, the price, the stock (docs/specs §1). */
	public static void captured(Minecraft client, CaptureRecord record) {
		// The catalog matters here for the same reason it does in the export: the record names the
		// item the way the catalog spells it, the container the way Minecraft does.
		java.util.function.UnaryOperator<String> names = ResolverService.canonicalNames(client);

		send(client, CaptureSummary.line(record, names),
				CaptureSummary.needsAttention(record, names) ? ChatFormatting.YELLOW : ChatFormatting.GREEN);
	}

	/**
	 * A shop that was reachable but is not the player's, so nothing was written (D-36).
	 *
	 * <p>Grey rather than yellow: nothing is wrong and there is nothing to fix — the mod is doing
	 * exactly what it says it does, and the line is there so the player can see it doing so.
	 */
	public static void notMyShop(Minecraft client, java.util.List<String> owners) {
		String line = CaptureSummary.notMyShop(owners);

		if (!line.isEmpty()) {
			send(client, line, ChatFormatting.GRAY);
		}
	}

	/** The state, in the words the player needs to act on it. */
	public static void announceState(Minecraft client) {
		if (RecordingState.isOn()) {
			send(client, "recording is ON — " + RecordingState.captures()
					+ " captured so far. /scribe off to stop.", ChatFormatting.GREEN);
		} else {
			send(client, "recording is off. /scribe on before restocking to capture your shops.",
					ChatFormatting.GRAY);
		}

		String scanEnded = AreaScanner.takeStopNotice();

		if (scanEnded != null) {
			send(client, scanEnded, ChatFormatting.YELLOW);
		}
	}

	/** What an area scan has to say as it goes: where it is reading, and what it just found (D-47). */
	public static void scanNote(Minecraft client, String message, ChatFormatting colour) {
		send(client, "scan: " + message, colour);
	}

	/**
	 * A scan's running count, above the hotbar rather than in chat (D-51). A fast walk finds signs twice
	 * a second, which would push everything else off the chat window. It shows whenever a sign is
	 * recorded, so a scan left running still cannot write anything unseen.
	 */
	public static void scanCount(int signs) {
		overlaySink.accept(Component.empty().append(PREFIX).append(Component.literal(
				"scan: " + signs + " shop sign" + (signs == 1 ? "" : "s")).withStyle(ChatFormatting.GREEN)));
	}

	private static void tick(Minecraft client) {
		if (announceIn < 0) {
			return;
		}

		if (announceIn-- == 0 && client.player != null) {
			announceState(client);
		}
	}

	private static void send(Minecraft client, String message, ChatFormatting colour) {
		sink.accept(Component.empty().append(PREFIX).append(Component.literal(message).withStyle(colour)));
	}

	/**
	 * Puts a line in the player's own chat log. Nothing leaves the client — this is the mod talking to
	 * the person running it, and the D-07 invariant (the mod sends nothing) is untouched.
	 *
	 * <p>26.2 renamed the route and, unusually for a rename, sharpened it. The HUD split in
	 * two — {@code Minecraft.gui} now holds a {@code Hud}, which owns the chat and the tab list — and
	 * the old catch-all {@code addMessage} became a pair: {@code addClientSystemMessage} and {@code
	 * addServerSystemMessage}. This mod's lines are client-generated, always, so the first is the
	 * honest one and the game's own API now says so.
	 */
	private static void toOverlay(Component message) {
		Minecraft client = Minecraft.getInstance();

		if (client != null && client.player != null) {
			client.player.sendOverlayMessage(message);
		}
	}

	private static void toChatHud(Component message) {
		Minecraft client = Minecraft.getInstance();

		if (client != null && client.gui != null) {
			client.gui.hud.getChat().addClientSystemMessage(message);
		}
	}
}
