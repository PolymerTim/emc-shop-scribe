package com.github.polymertim.emcshopscribe.mod;

import com.github.polymertim.emcshopscribe.core.CaptureRecord;
import com.github.polymertim.emcshopscribe.core.ResidenceChat;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Residence tagging (docs/specs/capture-and-export.md §5): watches chat go past, and remembers the
 * last {@code /res info} block the player was shown.
 *
 * <p><b>The mod never runs the command.</b> It sends nothing (D-07) — the player types
 * {@code /res info} when they want their captures tagged, and this reads the answer that was
 * already on their screen. Parsing lives in {@code …core.ResidenceChat}; this class is only the
 * wiring: which events carry chat, and when the cached residence stops being true.
 *
 * <p>The cache is dropped on disconnect (which includes every EMC server hop) and ignored outside
 * the dimension it was read in — a residence belongs to the world it was announced in, and a
 * capture in the Nether must not inherit the town's address.
 */
public final class ResidenceWatcher {

	private static final Logger LOGGER = LoggerFactory.getLogger(EmcShopScribeClient.MOD_ID);

	private static final ResidenceChat READER = new ResidenceChat();

	private static CaptureRecord.Residence residence;
	private static String dimension;

	private ResidenceWatcher() {
	}

	public static void register() {
		// Server-sent output — /res info's block arrives this way. The overlay flag marks action-bar
		// text, which is not chat and never carries the block.
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (!overlay) {
				accept(message);
			}
		});

		// Player chat, for the same reason a header line is required before anything is read: a
		// residence block relayed as player chat is still the block the player asked for.
		ClientReceiveMessageEvents.CHAT.register((message, signedMessage, sender, params, timestamp) -> accept(message));

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> forget());
	}

	/**
	 * {@return the last-seen residence if it belongs to this dimension, else null}
	 *
	 * @param dim the dimension the capture happened in, as written into the record
	 */
	public static synchronized CaptureRecord.Residence current(String dim) {
		return residence != null && dimension != null && dimension.equals(dim) ? residence : null;
	}

	/** Forgets the cached residence — a new connection is a new place until proven otherwise. */
	public static synchronized void forget() {
		residence = null;
		dimension = null;
		// And forget any half-read block. A disconnect between "Residence: …" and "Address: …"
		// would otherwise leave the reader mid-block, so the first labelled line after reconnecting
		// — on a different server, possibly a different town — would finish a block begun before it.
		READER.flush();
	}

	private static void accept(Component message) {
		if (message == null) {
			return;
		}

		// One Component may hold several lines; EMC's block arrives line by line, but a relay or a future
		// redesign could bundle it, and splitting costs nothing.
		for (String line : message.getString().split("\n")) {
			READER.accept(line).ifPresent(ResidenceWatcher::remember);
		}
	}

	private static synchronized void remember(CaptureRecord.Residence found) {
		residence = found;
		dimension = currentDimension();
		LOGGER.info("Residence noted from chat: {} (owner {}, address {})",
				found.name(), found.owner(), found.address());
	}

	private static String currentDimension() {
		Minecraft client = Minecraft.getInstance();
		return client.level == null ? null : client.level.dimension().identifier().toString();
	}
}
