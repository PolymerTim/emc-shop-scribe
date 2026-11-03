package com.github.polymertim.emcshopscribe.mod;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.github.polymertim.emcshopscribe.core.CaptureRecord;
import com.github.polymertim.emcshopscribe.core.ContainerCapture;
import com.github.polymertim.emcshopscribe.core.Position;
import com.github.polymertim.emcshopscribe.core.ShopLink;
import com.github.polymertim.emcshopscribe.core.StyledRun;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.PlainSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Reads sign blocks into the core's {@link CaptureRecord.SignSnapshot}, and finds which signs sit
 * on a container.
 *
 * <p><b>No NBT is parsed here</b>, deliberately. A dev probe measured what 1.21.11 actually stores and
 * found the 1.20-era assumption stale (see docs/ARCHITECTURE.md §Sign NBT); reading through
 * {@code getMessages} + a style visitor gives the (text, colour) runs the parser wants and survives
 * whatever Mojang does to the storage format next.
 *
 * <p><b>The search runs from the sign, not from the container</b> (D-17). EMC's rule is
 * the sign's: it looks at its own 6 cardinal neighbours and takes the best one by priority. A sign
 * beside the container the player opened may therefore belong to something else entirely — and it
 * will look completely normal, because EMC only checks the geometry when a customer buys, never
 * when the sign is created. So every nearby sign is re-resolved through {@link ShopLink} and kept
 * only if it lands back on this container.
 */
public final class SignReader {

	private SignReader() {
	}

	/**
	 * {@return the shop signs that sell from this container, in a stable order, each with the tier
	 * it linked through}
	 *
	 * @param parts  the container's block positions — two for a double chest, one otherwise
	 * @param anchor the position the container is filed under ({@link Containers#anchorOf})
	 */
	public static List<ContainerCapture.LinkedSign> linkedSigns(Level world, List<BlockPos> parts, BlockPos anchor) {
		Position target = position(anchor);
		Map<BlockPos, ContainerCapture.LinkedSign> found = new LinkedHashMap<>();

		for (BlockPos part : parts) {
			for (Direction direction : Containers.CARDINAL) {
				BlockPos signPos = part.relative(direction);

				if (found.containsKey(signPos) || !isShopCapableSign(world.getBlockState(signPos))) {
					continue;
				}

				linkOf(world, signPos)
						.filter(link -> link.anchor().equals(target))
						.flatMap(link -> read(world, signPos).map(sign -> ContainerCapture.LinkedSign.of(sign, link)))
						.ifPresent(linked -> found.put(signPos, linked));
			}
		}

		return List.copyOf(found.values());
	}

	/**
	 * {@return the container this sign sells from, by EMC's rule}
	 *
	 * <p>Everything game-side happens here — which neighbours hold containers, and which block a
	 * wall sign hangs on; the priority order itself lives in {@link ShopLink}, under unit test.
	 */
	public static Optional<ShopLink.Link> linkOf(Level world, BlockPos signPos) {
		Position sign = position(signPos);
		BlockPos attachedTo = attachmentOf(world, signPos);
		List<ShopLink.Candidate> candidates = new ArrayList<>();

		for (Direction direction : Containers.CARDINAL) {
			BlockPos neighbor = signPos.relative(direction);
			Optional<BlockPos> container = Containers.anchorAt(world, neighbor);

			if (container.isEmpty()) {
				continue;
			}

			ShopLink.Tier tier = ShopLink.tierOf(sign, position(neighbor),
					attachedTo == null ? null : position(attachedTo));

			if (tier != null) {
				candidates.add(new ShopLink.Candidate(tier, position(container.get())));
			}
		}

		return ShopLink.resolve(candidates);
	}

	/**
	 * Standing signs and wall signs only. Hanging signs are excluded deliberately, not by oversight:
	 * EMC cannot make a shop out of one at all (0.7 C9).
	 *
	 * <p><b>Read the class names carefully before touching this — they mean the opposite of what they
	 * used to (2026-08-13).</b> Under Yarn this read {@code SignBlock || WallSignBlock},
	 * and that was exact because Yarn's {@code SignBlock} was the <i>standing</i> sign and hanging
	 * signs were neither. In 26.2's names {@code SignBlock} is the <b>abstract base of all four</b> —
	 * verified with {@code javap}: {@code StandingSignBlock}, {@code WallSignBlock},
	 * {@code CeilingHangingSignBlock} and {@code WallHangingSignBlock} all extend it — so translating
	 * this line word for word would have quietly started matching hanging signs, and a decorative
	 * hanging sign that happened to copy the shop format would have been recorded as a shop.
	 *
	 * <p>What the port gets in exchange is a better test than the one it replaces: {@code
	 * PlainSignBlock} is an interface implemented by exactly {@code StandingSignBlock} and {@code
	 * WallSignBlock}, so "a sign that is not a hanging sign" is now one check that says so directly,
	 * rather than two {@code instanceof}s that happen to add up to it.
	 */
	private static boolean isShopCapableSign(BlockState state) {
		return state.getBlock() instanceof PlainSignBlock;
	}

	/** {@return the block a wall sign hangs on, or null for a standing sign} */
	private static BlockPos attachmentOf(Level world, BlockPos pos) {
		BlockState state = world.getBlockState(pos);

		if (!(state.getBlock() instanceof WallSignBlock)) {
			return null;
		}

		// A wall sign's FACING is the direction it is read from; it hangs on the block behind it.
		return pos.relative(state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite());
	}

	private static Position position(BlockPos pos) {
		return new Position(pos.getX(), pos.getY(), pos.getZ());
	}

	/** {@return the sign at this position, or empty unless it is a kind of sign EMC can make a shop of} */
	public static Optional<CaptureRecord.SignSnapshot> readShopCapable(Level world, BlockPos pos) {
		return isShopCapableSign(world.getBlockState(pos)) ? read(world, pos) : Optional.empty();
	}

	/** {@return the sign at this position, or empty when the block is not a sign} */
	public static Optional<CaptureRecord.SignSnapshot> read(Level world, BlockPos pos) {
		if (!(world.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
			return Optional.empty();
		}

		BlockState state = world.getBlockState(pos);
		List<Component> front = sign.getText(SignTextSlot.FRONT).getMessages(false);
		List<Component> back = sign.getText(SignTextSlot.BACK).getMessages(false);

		return Optional.of(new CaptureRecord.SignSnapshot(
				new Position(pos.getX(), pos.getY(), pos.getZ()),
				BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(),
				facingOf(state),
				plainLines(front),
				styledLines(front),
				plainLines(back)));
	}

	/**
	 * {@return which way the sign is read from, or null for a standing sign} Standing signs use a
	 * 16-step rotation rather than a facing; the field is informational, so reporting null beats
	 * inventing a compass direction that is only approximately true.
	 */
	private static String facingOf(BlockState state) {
		return state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
				? state.getValue(BlockStateProperties.HORIZONTAL_FACING).getSerializedName()
				: null;
	}

	private static List<String> plainLines(List<Component> messages) {
		List<String> lines = new ArrayList<>(messages.size());

		for (Component message : messages) {
			lines.add(message.getString());
		}

		return List.copyOf(lines);
	}

	/** The (text, colour) runs of each line — the buy-green / sell-red evidence the parser scores. */
	private static List<List<StyledRun>> styledLines(List<Component> messages) {
		List<List<StyledRun>> lines = new ArrayList<>(messages.size());

		for (Component message : messages) {
			List<StyledRun> runs = new ArrayList<>();
			message.visit((FormattedText.StyledContentConsumer<Object>) (style, string) -> {
				runs.add(new StyledRun(string, colorName(style)));
				return Optional.empty();
			}, Style.EMPTY);
			lines.add(List.copyOf(runs));
		}

		return List.copyOf(lines);
	}

	/**
	 * {@return the colour name the parser scores on, or null for unstyled text}
	 *
	 * <p>26.2 calls this {@code serialize()} where 1.21.11's Yarn called it {@code getName()}.
	 * Same answer — a named colour by name, a custom one as {@code #rrggbb} — but a rename the
	 * compiler cannot vouch for, so it was checked against the game's own class rather than assumed:
	 * green/red naming is what the whole buy/sell distinction rests on (sign-grammar.md §2).
	 */
	private static String colorName(Style style) {
		return style.getColor() == null ? null : style.getColor().serialize();
	}
}
