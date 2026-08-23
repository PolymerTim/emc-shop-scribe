package com.github.polymertim.emcshopscribe.mod;

import java.util.List;
import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

/**
 * What counts as a shop container, where it lives, and what is plumbed into it — the block-level
 * facts both the capture hook and the sign linker need (docs/specs/capture-and-export.md §2–3).
 */
public final class Containers {

	/** The 6 cardinal neighbours: EMC's whole search space for linking (D-17). */
	public static final Direction[] CARDINAL = Direction.values();

	private Containers() {
	}

	/**
	 * The blocks an EMC shop sells out of.
	 *
	 * <p><b>Widened 2026-08-11 (D-30), and the old list was not merely incomplete — it was
	 * a silent mislink.</b> EMC's own wiki names chests, trapped chests, barrels and shulker boxes;
	 * the owner tested further and found a <b>furnace, a dropper, a dispenser and a hopper</b> all
	 * work as shop containers too. That matters because the eligible set feeds the <i>priority</i>
	 * search (D-17), not just the capture hook: since <b>Below beats Attached</b>, a hopper under a
	 * sign wins in EMC's search while a mod that cannot see hoppers reports the barrel the sign hangs
	 * on — wrong container, wrong stock, and nothing in the record that looks unusual.
	 *
	 * <p>The rule drawn here, one step wider than what was measured and one step narrower than "any
	 * block that holds items": <b>a block the player opens as a container screen</b>. That takes in
	 * every measured case, their obvious siblings (trapped chest with chest, blast furnace and smoker
	 * with furnace, dropper with dispenser), and the two remaining openable stores — brewing stand
	 * and crafter. It deliberately leaves out lecterns, jukeboxes, decorated pots and chiseled
	 * bookshelves: they hold an item stack in code, but nobody stocks a shop from one, and a false
	 * candidate is not harmless — it <b>steals the link</b> from the real container and the shop then
	 * records nothing at all. Ender chests stay excluded by construction ({@code EnderChestBlock} is
	 * not a {@code ChestBlock}) and by design (§1: the contents are the player's, not the shop's).
	 *
	 * <p>Kept in step with {@code ContainerWatcher.isContainerScreen}: a block that can win a link and
	 * then cannot be snapshotted when the player opens it would be a shop the mod can never record.
	 */
	public static boolean isCapturable(BlockState state) {
		Block block = state.getBlock();

		return block instanceof ChestBlock              // chests and trapped chests
				|| block instanceof BarrelBlock
				|| block instanceof ShulkerBoxBlock
				|| block instanceof HopperBlock
				|| block instanceof DispenserBlock      // dispensers and droppers
				|| block instanceof AbstractFurnaceBlock // furnaces, blast furnaces, smokers
				|| block instanceof BrewingStandBlock
				|| block instanceof CrafterBlock;
	}

	/**
	 * {@return the block positions this container occupies} Two for a double chest, one otherwise,
	 * empty when the block is not a container.
	 */
	public static List<BlockPos> parts(Level world, BlockPos pos) {
		BlockState state = world.getBlockState(pos);

		if (!isCapturable(state)) {
			return List.of();
		}

		if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
			BlockPos other = pos.relative(ChestBlock.getConnectedDirection(state));

			if (world.getBlockState(other).getBlock() instanceof ChestBlock) {
				return List.of(pos, other);
			}
		}

		return List.of(pos);
	}

	/**
	 * {@return the position a container is filed under} A double chest has two, and which one the
	 * player clicked — or which half a sign happens to sit beside — must not change the record:
	 * exports key on this position, so the halves are ordered and the lower one always wins (D-16a).
	 */
	public static BlockPos anchorOf(List<BlockPos> parts) {
		BlockPos anchor = parts.get(0);

		for (BlockPos part : parts) {
			if (part.getX() < anchor.getX()
					|| (part.getX() == anchor.getX() && part.getZ() < anchor.getZ())) {
				anchor = part;
			}
		}

		return anchor;
	}

	/** {@return the anchor of the container at this position, or empty when there is none} */
	public static Optional<BlockPos> anchorAt(Level world, BlockPos pos) {
		List<BlockPos> parts = parts(world, pos);
		return parts.isEmpty() ? Optional.empty() : Optional.of(anchorOf(parts));
	}

	/**
	 * {@return true when a hopper adjacent to the container points into it} A hopper-fed shop's
	 * visible stock is a lower bound — "more behind the wall" (§3). A hopper above pointing down
	 * counts, which is the usual restocking arrangement.
	 *
	 * <p><b>Since D-30 the two roles overlap and that is correct, not a clash:</b> the same hopper can
	 * be this container's feeder <i>and</i> a candidate container in its own right for some nearby
	 * sign. The flags are computed from the container outwards and the link from the sign outwards, so
	 * neither answer depends on the other — a hopper feeding a barrel sets {@code feeder} here whether
	 * or not a sign elsewhere sells out of it.
	 */
	public static boolean hasFeeder(Level world, List<BlockPos> parts) {
		for (BlockPos part : parts) {
			for (Direction direction : CARDINAL) {
				BlockPos neighbor = part.relative(direction);
				BlockState state = world.getBlockState(neighbor);

				if (state.getBlock() instanceof HopperBlock
						&& neighbor.relative(state.getValue(HopperBlock.FACING)).equals(part)) {
					return true;
				}
			}
		}

		return false;
	}

	/** {@return true when a hopper sits directly below the container} Hoppers pull from above (§3). */
	public static boolean hasDrain(Level world, List<BlockPos> parts) {
		for (BlockPos part : parts) {
			if (world.getBlockState(part.below()).getBlock() instanceof HopperBlock) {
				return true;
			}
		}

		return false;
	}
}
