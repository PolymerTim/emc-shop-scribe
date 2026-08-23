package com.github.polymertim.emcshopscribe.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * EMC's sign→container linking rule, measured in game and kept here as arithmetic
 * (docs/specs/capture-and-export.md §2, decision D-17; evidence:
 * research/sign-ground-truth.md 2026-07-26 addendum).
 *
 * <p>The rule, in full:
 *
 * <ol>
 *   <li>Only the <b>6 cardinally adjacent blocks of the sign</b> are eligible. No diagonals, no air
 *       gaps, no range.</li>
 *   <li>When several of them hold containers, a fixed priority order decides:
 *       <b>Below &gt; Attached &gt; Above &gt; East &gt; North &gt; West &gt; South</b>.</li>
 *   <li>The winner is final — a lower-priority container is never consulted, even when the winner
 *       is empty.</li>
 * </ol>
 *
 * <p><b>The sign chooses; the container has no say.</b> That is why this resolves from the sign
 * outward and why the capture path must re-run it per sign rather than assume a sign near an opened
 * container belongs to it: EMC never checks placement when a sign is created (only when a customer
 * buys), so perfectly finalized signs exist that link to nothing, or to the barrel below rather than
 * the chest the player just opened.
 *
 * <p>Pure Java, no Minecraft imports — the game side supplies positions and says which of them hold
 * containers; every decision happens here, under unit test.
 */
public final class ShopLink {

	/**
	 * Where a container sits relative to a sign, <b>declared in EMC's priority order</b> — the enum
	 * order IS the rule, so {@link Enum#compareTo} decides winners.
	 *
	 * <p>{@link #ATTACHED} is the block a wall sign hangs on. It is a position, not an orientation:
	 * an attached sign still occupies its own block, and apart from this tier a sign's facing is
	 * irrelevant to linking — only compass direction counts.
	 */
	public enum Tier { BELOW, ATTACHED, ABOVE, EAST, NORTH, WEST, SOUTH }

	/** A container that qualifies for a sign: its tier, and the position the record files it under. */
	public record Candidate(Tier tier, Position anchor) {
	}

	/**
	 * The container a sign sells from.
	 *
	 * @param runnersUp the tiers the priority rule beat, in priority order — empty in the ordinary
	 *                  one-container case. Non-empty means the rule had to make a choice, which the
	 *                  record flags: the order is derived from in-game testing rather than quoted
	 *                  from EMC's source, so a wrong link should be visible, not silent.
	 */
	public record Link(Position anchor, Tier tier, List<Tier> runnersUp) {

		public Link {
			runnersUp = List.copyOf(runnersUp);
		}

		public boolean tie() {
			return !runnersUp.isEmpty();
		}
	}

	private ShopLink() {
	}

	/**
	 * {@return which container this sign sells from, or empty when none of its 6 neighbours holds
	 * one}
	 *
	 * <p>Candidates sharing an anchor (the two halves of a double chest are one container) collapse
	 * to their best tier before the winner is picked, so a double chest cannot out-vote itself.
	 */
	public static Optional<Link> resolve(Collection<Candidate> candidates) {
		Map<Tier, Position> byTier = new EnumMap<>(Tier.class);

		for (Candidate candidate : candidates) {
			if (candidate == null || candidate.tier() == null || candidate.anchor() == null) {
				continue;
			}
			byTier.putIfAbsent(candidate.tier(), candidate.anchor());
		}

		if (byTier.isEmpty()) {
			return Optional.empty();
		}

		List<Tier> tiers = new ArrayList<>(byTier.keySet());   // EnumMap iterates in declaration order
		Tier winner = tiers.get(0);
		Position anchor = byTier.get(winner);
		List<Tier> runnersUp = new ArrayList<>();

		for (Tier tier : tiers.subList(1, tiers.size())) {
			if (!byTier.get(tier).equals(anchor)) {
				runnersUp.add(tier);
			}
		}

		return Optional.of(new Link(anchor, winner, runnersUp));
	}

	/**
	 * {@return the tier a block sits in relative to a sign, or null when it is not one of the sign's
	 * 6 cardinal neighbours}
	 *
	 * @param attachedTo the block a wall sign hangs on, or null for a standing sign
	 */
	public static Tier tierOf(Position sign, Position block, Position attachedTo) {
		int dx = block.x() - sign.x();
		int dy = block.y() - sign.y();
		int dz = block.z() - sign.z();

		if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) != 1) {
			return null;
		}
		if (dy == -1) {
			return Tier.BELOW;
		}
		if (block.equals(attachedTo)) {
			return Tier.ATTACHED;
		}
		if (dy == 1) {
			return Tier.ABOVE;
		}
		if (dx == 1) {
			return Tier.EAST;
		}
		if (dz == -1) {
			return Tier.NORTH;
		}
		if (dx == -1) {
			return Tier.WEST;
		}
		return Tier.SOUTH;
	}
}
