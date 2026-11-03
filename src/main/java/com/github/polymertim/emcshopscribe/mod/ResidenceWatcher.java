package com.github.polymertim.emcshopscribe.mod;

import java.util.ArrayList;
import java.util.List;

import com.github.polymertim.emcshopscribe.core.CaptureRecord;
import com.github.polymertim.emcshopscribe.core.ResidenceChat;
import com.github.polymertim.emcshopscribe.core.TownGrid;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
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
 * <p>The cache is dropped on every join as well as on disconnect, because an EMC server hop fires
 * only the join (D-50), and ignored outside the dimension it was read in — a residence belongs to
 * the world it was announced in, and a capture in the Nether must not inherit the town's address.
 */
public final class ResidenceWatcher {

	private static final Logger LOGGER = LoggerFactory.getLogger(EmcShopScribeClient.MOD_ID);

	private static final ResidenceChat READER = new ResidenceChat();

	private static CaptureRecord.Residence residence;
	private static String dimension;

	/** Every block shown on this server, for the area scan: where the player stood, and what it said. */
	private static final List<Note> NOTES = new ArrayList<>();

	private record Note(String dim, BlockPos at, CaptureRecord.Residence residence) {
	}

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

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> forget());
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

	/**
	 * {@return the newest residence shown while the player stood on this plot, or null}
	 *
	 * <p>For the area scan (D-47, D-51): {@code /res info} names the residence underfoot at that moment,
	 * so it says nothing about any other plot, and it stays true of this one after the player has run
	 * it on another. It lasts until they leave the server.
	 */
	public static synchronized CaptureRecord.Residence currentOn(String dim, TownGrid.Plot plot) {
		for (int i = NOTES.size() - 1; i >= 0; i--) {
			Note note = NOTES.get(i);

			if (note.dim().equals(dim) && plot.contains(note.at().getX(), note.at().getZ())) {
				return note.residence();
			}
		}

		return null;
	}

	/** Forgets the cached residence — a new connection is a new place until proven otherwise. */
	public static synchronized void forget() {
		residence = null;
		dimension = null;
		NOTES.clear();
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
		Minecraft client = Minecraft.getInstance();

		if (client.player != null && dimension != null) {
			NOTES.add(new Note(dimension, client.player.blockPosition(), found));
		}

		LOGGER.info("Residence noted from chat: {} (owner {}, address {})",
				found.name(), found.owner(), found.address());
	}

	private static String currentDimension() {
		Minecraft client = Minecraft.getInstance();
		return client.level == null ? null : client.level.dimension().identifier().toString();
	}
}
