package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * EMC's linking rule as measured in game on 2026-07-26 (D-17): 6 cardinal neighbours of
 * the sign, resolved by Below &gt; Attached &gt; Above &gt; East &gt; North &gt; West &gt; South,
 * winner takes all. Every row here traces to an observation in
 * research/sign-ground-truth.md's 2026-07-26 addendum.
 */
class ShopLinkTest {

	/** The sign sits at the origin in every case; Minecraft's north is -z, east is +x. */
	private static final Position SIGN = new Position(0, 64, 0);

	@Nested
	@DisplayName("Which blocks are even eligible (C3/C4/C5)")
	class Eligibility {

		@Test
		@DisplayName("all six cardinal neighbours qualify (C4: 'yes for cardinal — all 6')")
		void sixNeighbours() {
			assertEquals(ShopLink.Tier.BELOW, tier(0, -1, 0));
			assertEquals(ShopLink.Tier.ABOVE, tier(0, 1, 0));
			assertEquals(ShopLink.Tier.EAST, tier(1, 0, 0));
			assertEquals(ShopLink.Tier.WEST, tier(-1, 0, 0));
			assertEquals(ShopLink.Tier.NORTH, tier(0, 0, -1));
			assertEquals(ShopLink.Tier.SOUTH, tier(0, 0, 1));
		}

		@Test
		@DisplayName("diagonals do not (C4: 'no for diagonal')")
		void noDiagonals() {
			assertNull(tier(1, 0, 1));
			assertNull(tier(1, 1, 0));
			assertNull(tier(1, 1, 1));
		}

		@Test
		@DisplayName("an air gap does not (C5)")
		void noAirGap() {
			assertNull(tier(0, 2, 0));
			assertNull(tier(2, 0, 0));
		}

		@Test
		@DisplayName("the sign's own block is not a candidate")
		void notItself() {
			assertNull(tier(0, 0, 0));
		}

		private ShopLink.Tier tier(int dx, int dy, int dz) {
			return ShopLink.tierOf(SIGN, at(dx, dy, dz), null);
		}
	}

	@Nested
	@DisplayName("Attached is a position, not an orientation (C7 note)")
	class Attachment {

		@Test
		@DisplayName("the block a wall sign hangs on is ATTACHED, not its compass direction")
		void attachedBeatsCompass() {
			Position support = at(1, 0, 0);
			assertEquals(ShopLink.Tier.ATTACHED, ShopLink.tierOf(SIGN, support, support));
			assertEquals(ShopLink.Tier.EAST, ShopLink.tierOf(SIGN, support, null));
		}

		@Test
		@DisplayName("a standing sign on a chest still links below it (C1)")
		void standingOnTop() {
			assertEquals(ShopLink.Tier.BELOW, ShopLink.tierOf(SIGN, at(0, -1, 0), null));
		}
	}

	@Nested
	@DisplayName("The priority order (C7 — the finding that reshaped 2.2)")
	class Priority {

		@Test
		@DisplayName("below beats everything, including the block the sign is attached to")
		void belowWins() {
			ShopLink.Link link = resolve(
					new ShopLink.Candidate(ShopLink.Tier.ATTACHED, at(1, 0, 0)),
					new ShopLink.Candidate(ShopLink.Tier.BELOW, at(0, -1, 0)));

			assertEquals(at(0, -1, 0), link.anchor());
			assertEquals(ShopLink.Tier.BELOW, link.tier());
			assertTrue(link.tie(), "the rule had to choose, so the record should say so");
			assertEquals(List.of(ShopLink.Tier.ATTACHED), link.runnersUp());
		}

		@Test
		@DisplayName("attached beats above, above beats every compass direction")
		void middleTiers() {
			assertEquals(ShopLink.Tier.ATTACHED, resolve(
					new ShopLink.Candidate(ShopLink.Tier.ABOVE, at(0, 1, 0)),
					new ShopLink.Candidate(ShopLink.Tier.ATTACHED, at(1, 0, 0))).tier());

			assertEquals(ShopLink.Tier.ABOVE, resolve(
					new ShopLink.Candidate(ShopLink.Tier.EAST, at(1, 0, 0)),
					new ShopLink.Candidate(ShopLink.Tier.ABOVE, at(0, 1, 0))).tier());
		}

		@Test
		@DisplayName("the compass order is east, north, west, south")
		void compassOrder() {
			assertEquals(ShopLink.Tier.EAST, resolve(
					new ShopLink.Candidate(ShopLink.Tier.SOUTH, at(0, 0, 1)),
					new ShopLink.Candidate(ShopLink.Tier.WEST, at(-1, 0, 0)),
					new ShopLink.Candidate(ShopLink.Tier.NORTH, at(0, 0, -1)),
					new ShopLink.Candidate(ShopLink.Tier.EAST, at(1, 0, 0))).tier());

			assertEquals(ShopLink.Tier.NORTH, resolve(
					new ShopLink.Candidate(ShopLink.Tier.SOUTH, at(0, 0, 1)),
					new ShopLink.Candidate(ShopLink.Tier.WEST, at(-1, 0, 0)),
					new ShopLink.Candidate(ShopLink.Tier.NORTH, at(0, 0, -1))).tier());

			assertEquals(ShopLink.Tier.WEST, resolve(
					new ShopLink.Candidate(ShopLink.Tier.SOUTH, at(0, 0, 1)),
					new ShopLink.Candidate(ShopLink.Tier.WEST, at(-1, 0, 0))).tier());
		}

		@Test
		@DisplayName("every loser is listed, in priority order, for the audit note")
		void runnersUpAreOrdered() {
			ShopLink.Link link = resolve(
					new ShopLink.Candidate(ShopLink.Tier.SOUTH, at(0, 0, 1)),
					new ShopLink.Candidate(ShopLink.Tier.ABOVE, at(0, 1, 0)),
					new ShopLink.Candidate(ShopLink.Tier.BELOW, at(0, -1, 0)),
					new ShopLink.Candidate(ShopLink.Tier.EAST, at(1, 0, 0)));

			assertEquals(List.of(ShopLink.Tier.ABOVE, ShopLink.Tier.EAST, ShopLink.Tier.SOUTH), link.runnersUp());
		}

		@Test
		@DisplayName("no container anywhere means no link — the sign sells from nothing")
		void nothingQualifies() {
			assertEquals(Optional.empty(), ShopLink.resolve(List.of()));
		}
	}

	@Nested
	@DisplayName("Double chests are one container (C6, D-16a)")
	class DoubleChests {

		@Test
		@DisplayName("two halves at two tiers do not count as a tie — same anchor, one container")
		void halvesShareAnAnchor() {
			Position anchor = at(0, -1, 0);
			ShopLink.Link link = resolve(
					new ShopLink.Candidate(ShopLink.Tier.BELOW, anchor),
					new ShopLink.Candidate(ShopLink.Tier.EAST, anchor));

			assertEquals(anchor, link.anchor());
			assertFalse(link.tie(), "one container cannot compete with itself");
		}
	}

	private static ShopLink.Link resolve(ShopLink.Candidate... candidates) {
		return ShopLink.resolve(List.of(candidates)).orElseThrow();
	}

	private static Position at(int dx, int dy, int dz) {
		return new Position(SIGN.x() + dx, SIGN.y() + dy, SIGN.z() + dz);
	}
}
