package com.github.polymertim.emcshopscribe.mod;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.github.polymertim.emcshopscribe.core.CaptureRecord;
import com.github.polymertim.emcshopscribe.core.Config;
import com.github.polymertim.emcshopscribe.core.ContainerCapture;
import com.github.polymertim.emcshopscribe.core.Position;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.CrafterMenu;
import net.minecraft.world.inventory.DispenserMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Mode 1's capture hook (docs/specs/capture-and-export.md §1).
 *
 * <p>The client never receives "you opened the chest at x/y/z" as one message, so the position and
 * the contents arrive separately and have to be joined:
 *
 * <ol>
 *   <li>a use-block interaction on a container block notes the position — an observation only, the
 *       event is always passed through untouched;</li>
 *   <li>the container screen opens a tick or two later and binds to that freshly-noted position;</li>
 *   <li>the contents arrive by packet while the screen is open, so a snapshot is kept up to date on
 *       every screen tick and the last one — the settled state, after any restocking — is the one
 *       that counts;</li>
 *   <li>on close, the signs on the container decide whether any of this is written at all
 *       ({@link ContainerCapture}).</li>
 * </ol>
 *
 * <p>Three things this deliberately never captures (§1): shulker boxes opened from the inventory
 * (they have no block position, so nothing is ever noted for them to bind to), ender chests, and
 * any screen the player did not open by clicking a container block. And while recording is off,
 * step 1 does not even run — an opened container is not remembered and cannot be captured
 * retroactively (D-14).
 */
public final class ContainerWatcher {

	private static final Logger LOGGER = LoggerFactory.getLogger(EmcShopScribeClient.MOD_ID);

	/**
	 * How long a noted position stays usable. The screen follows the interaction within a tick or
	 * two; a couple of seconds is generous for a laggy server and short enough that an interaction
	 * which never opened anything cannot be picked up by an unrelated screen later.
	 */
	private static final long NOTE_LIFETIME_MILLIS = 2_000;

	private static BlockPos notedPos;
	private static long notedAt;

	private static Screen boundScreen;
	private static BlockPos openPos;
	private static List<CaptureRecord.ItemStack> lastContents;
	private static int lastSlots;

	private ContainerWatcher() {
	}

	public static void register() {
		UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
			noteInteraction(world, hit.getBlockPos());
			// Passive to the bone: we watch the interaction, we never change its outcome (D-07).
			return InteractionResult.PASS;
		});

		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> onScreenOpened(screen));

		// An EMC server hop fires only the join (D-50).
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> forget());
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> forget());
	}

	// ---------------------------------------------------------------- step 1: note the position

	private static void noteInteraction(Level world, BlockPos pos) {
		if (!RecordingState.isOn() || !world.isClientSide()) {
			return;
		}

		if (Containers.isCapturable(world.getBlockState(pos))) {
			notedPos = pos;
			notedAt = System.currentTimeMillis();
		}
	}

	// ---------------------------------------------------------------- step 2: bind the screen

	private static void onScreenOpened(Screen screen) {
		// The screen we are already watching, laid out again — see listenTo(). Everything we know
		// about it is still true (same screen, same container, same contents); what is gone is our
		// subscription to it, so re-take it and change nothing else.
		if (screen == boundScreen && screen instanceof AbstractContainerScreen<?> rebound) {
			listenTo(rebound);
			return;
		}

		BlockPos pos = takeNote();

		if (pos == null || !(screen instanceof AbstractContainerScreen<?> handled)
				|| !isContainerScreen(handled.getMenu())) {
			return;
		}

		boundScreen = screen;
		openPos = pos;
		lastContents = List.of();
		lastSlots = 0;

		listenTo(handled);
	}

	/**
	 * Subscribes to the two things we need from a container screen: its ticks, and its removal.
	 *
	 * <p>Separate from {@link #onScreenOpened} because it has to be done <b>more than once per
	 * screen</b>. Fabric keeps these events on the screen instance and rebuilds them from scratch
	 * every time the screen is laid out again — and a screen is laid out again on every window
	 * resize, fullscreen toggle and monitor change, not only when it opens. Both of our listeners
	 * are thrown away at that moment; without this, a player who resized the window while a shop
	 * chest was open would close it to complete silence — no snapshot, no record, no chat line, and
	 * no hint that anything had been missed. (Verified against fabric-screen-api-v1's
	 * {@code ScreenMixin}, which recreates the events at the HEAD of both {@code init} and
	 * {@code resize}.)
	 *
	 * <p>A layout pass may fire {@code AFTER_INIT} twice, which registers the pair twice; that is
	 * harmless — the snapshot is idempotent, and the second close finds the state already forgotten
	 * and returns.
	 */
	private static void listenTo(AbstractContainerScreen<?> screen) {
		ScreenEvents.afterTick(screen).register(ignored -> snapshot(screen.getMenu()));
		ScreenEvents.remove(screen).register(ignored -> onScreenClosed());
	}

	/** {@return the noted position if it is still fresh} The note is single-use either way. */
	private static BlockPos takeNote() {
		BlockPos pos = notedPos;
		notedPos = null;
		return pos != null && System.currentTimeMillis() - notedAt <= NOTE_LIFETIME_MILLIS ? pos : null;
	}

	/**
	 * The screens a shop container opens as — kept in step with {@link Containers#isCapturable}, whose
	 * javadoc carries the reasoning for the set (D-30).
	 *
	 * <p>Widened 2026-08-11 from chest/barrel/shulker: EMC sells out of furnaces, droppers, dispensers
	 * and hoppers too, so refusing their screens would leave a shop the link search can find and the
	 * capture path can never record. Still excluded, and this is the list's reason for existing:
	 * villager and merchant trades, crafting and enchanting UIs, anvils, beacons, lecterns — screens a
	 * player opens without opening a container's stock.
	 */
	private static boolean isContainerScreen(AbstractContainerMenu handler) {
		return handler instanceof ChestMenu                 // chests, barrels, droppers, dispensers
				|| handler instanceof ShulkerBoxMenu
				|| handler instanceof HopperMenu
				|| handler instanceof DispenserMenu
				|| handler instanceof AbstractFurnaceMenu   // furnace, blast furnace, smoker
				|| handler instanceof BrewingStandMenu
				|| handler instanceof CrafterMenu;
	}

	// ---------------------------------------------------------------- step 3: snapshot contents

	/**
	 * Every slot of the container's own inventory, player inventory excluded.
	 *
	 * <p><b>Which slots count as stock (an open question, answered rather than papered over):
	 * all of them.</b> A furnace has three with different meanings — input, fuel, output — and a
	 * brewing stand five, so "stock" could plausibly have meant the output slot only. It does not, for
	 * two reasons. EMC runs on Bukkit, where a furnace's three slots are one {@code Inventory} and the
	 * ordinary way to count or remove an item spans all of them; and D-29 already narrows the count to
	 * <b>the item this sign sells</b>, so fuel and input can only inflate a total when the shop sells
	 * the very item sitting in them — a shop selling coal out of a furnace whose fuel slot holds coal,
	 * which is a build EMC would sell from too. Counting a subset would be the riskier guess: it
	 * under-reports stock that is really there, silently.
	 */
	private static void snapshot(AbstractContainerMenu handler) {
		List<CaptureRecord.ItemStack> contents = new ArrayList<>();
		int slots = 0;

		for (Slot slot : handler.slots) {
			if (slot.container instanceof Inventory) {
				continue;
			}

			slots++;
			ItemStack stack = slot.getItem();

			if (!stack.isEmpty()) {
				contents.add(new CaptureRecord.ItemStack(
						BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),
						stack.getHoverName().getString(),
						stack.getCount()));
			}
		}

		lastContents = List.copyOf(contents);
		lastSlots = slots;
	}

	// ---------------------------------------------------------------- step 4: decide and write

	private static void onScreenClosed() {
		BlockPos pos = openPos;
		List<CaptureRecord.ItemStack> contents = lastContents;
		int slots = lastSlots;
		forget();

		Minecraft client = Minecraft.getInstance();

		// Re-checked because the player may have switched recording off with the screen still open;
		// nothing opened before the switch went on may be captured after the fact.
		if (pos == null || contents == null || !RecordingState.isOn()
				|| client.level == null || client.player == null) {
			return;
		}

		List<BlockPos> parts = Containers.parts(client.level, pos);

		if (parts.isEmpty()) {
			return;         // the block went away while the screen was open
		}

		BlockPos anchor = Containers.anchorOf(parts);
		String account = client.player.getGameProfile().name();
		String dim = client.level.dimension().identifier().toString();

		ContainerCapture.Observation observation = new ContainerCapture.Observation(
				Instant.now(),
				account,
				dim,
				ServerWatcher.current(client),                // the tab-list header names it (D-18)
				ResidenceWatcher.current(dim),                // the last /res info block the player saw
				ContainerCapture.snapshot(
						new Position(anchor.getX(), anchor.getY(), anchor.getZ()),
						BuiltInRegistries.BLOCK.getKey(client.level.getBlockState(anchor).getBlock()).toString(),
						parts.size() > 1,
						contents,
						slots,
						Containers.hasFeeder(client.level, parts),
						Containers.hasDrain(client.level, parts)),
				SignReader.linkedSigns(client.level, parts, anchor));

		// The empty case is the point of D-13, not an error: no shop sign means no record, no
		// count, and no file — the container the player opened is simply none of the mod's business.
		// Several records means several shop signs sell from this one container (D-19).
		Config config = ConfigService.get(client);
		ContainerCapture.Capture capture = ContainerCapture.capture(
				observation,
				config.accountsFor(account),
				config.captureOnlyMyShops(),
				ResolverService.forClient(client));

		// Somebody else's shop, reachable because their residence lets visitors open its containers
		// (D-36). Nothing is written; the player is told why, because a working shop that records
		// nothing is otherwise indistinguishable from a mod that has stopped working.
		if (!capture.skippedOwners().isEmpty()) {
			LOGGER.info("Not recording {} at {} — not one of this player's accounts",
					capture.skippedOwners(), anchor);
			ScribeFeedback.notMyShop(client, capture.skippedOwners());
		}

		for (CaptureRecord captured : capture.records()) {
			if (CaptureService.append(client, captured)) {
				LOGGER.info("Captured {} at {} ({} stacks)", captured.parse().itemText(), anchor, contents.size());
				// Visible proof, one line per shop — the player is restocking, not reading logs.
				ScribeFeedback.captured(client, captured);
			}
		}
	}

	private static void forget() {
		boundScreen = null;
		openPos = null;
		lastContents = null;
		lastSlots = 0;
	}
}
