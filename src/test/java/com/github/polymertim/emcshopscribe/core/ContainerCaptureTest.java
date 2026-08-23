package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * The core capture rule (a container with a shop sign produces a correct record, one without
 * produces nothing at all — D-13) and what "linked" means: one record per
 * linked sign (D-19), and {@code linkAmbiguous} reserved for a priority tie (D-17).
 * Spec: docs/specs/capture-and-export.md §1–2.
 */
class ContainerCaptureTest {

	private static final String ME = "FierendenMDS";

	@Nested
	@DisplayName("What gets recorded at all (D-13)")
	class WhatIsRecorded {

		@Test
		@DisplayName("a container with a shop sign on it produces a record")
		void shopSignProducesRecord() {
			List<CaptureRecord> records = capture(linked(shopSign(0, 65, 0, ME, "64", "B 128", "Lime Gl Tcotta")));

			assertEquals(1, records.size());
			CaptureRecord record = records.get(0);
			assertEquals(CaptureRecord.Mode.CONTAINER, record.mode());
			assertEquals(ME, record.parse().owner());
			assertEquals(64, record.parse().lotQty());
			assertEquals(128, record.parse().buy().amount());
			assertEquals("Lime Gl Tcotta", record.parse().itemText());
			assertFalse(record.linkAmbiguous(), "one qualifying container is not a tie");
		}

		@Test
		@DisplayName("a container with NO sign at all produces nothing")
		void noSignProducesNothing() {
			assertEquals(List.of(), capture());
		}

		@Test
		@DisplayName("a container with a non-shop sign produces nothing")
		void nonShopSignProducesNothing() {
			assertEquals(List.of(), capture(linked(shopSign(0, 65, 0, "Storage", "Spare", "tools", "here"))));
		}

		@Test
		@DisplayName("a ## PENDING ## sign is not yet a shop, so nothing is recorded")
		void pendingSignProducesNothing() {
			assertEquals(List.of(), capture(linked(shopSign(0, 65, 0, ME, "1", "B 1K", "## PENDING ##"))));
		}
	}

	@Nested
	@DisplayName("Several signs on one container (D-19)")
	class SeveralSigns {

		@Test
		@DisplayName("two shop signs on one container produce two records, not a choice")
		void twoSignsTwoRecords() {
			List<CaptureRecord> records = capture(
					linked(shopSign(5, 65, 0, ME, "1", "B 5", "Stone")),
					linked(shopSign(1, 65, 0, ME, "64", "B 128", "Lime Gl Tcotta")));

			assertEquals(2, records.size(), "one barrel can sell two items — both are real shops");
			assertEquals("Lime Gl Tcotta", records.get(0).parse().itemText(), "position order, not arrival order");
			assertEquals("Stone", records.get(1).parse().itemText());
			assertFalse(records.get(0).linkAmbiguous(), "sharing a container is not ambiguity");
			assertFalse(records.get(1).linkAmbiguous());
			assertTrue(records.get(0).parse().notes().stream().anyMatch(n -> n.contains("one of 2 shop signs")),
					"each record should say it shares the container: " + records.get(0).parse().notes());
		}

		@Test
		@DisplayName("both records carry the same container snapshot, so the export can pair them")
		void sameContainerSnapshot() {
			List<CaptureRecord> records = capture(
					linked(shopSign(1, 65, 0, ME, "1", "B 5", "Stone")),
					linked(shopSign(2, 65, 0, ME, "64", "B 128", "Lime Gl Tcotta")));

			assertEquals(records.get(0).container(), records.get(1).container());
		}

		@Test
		@DisplayName("someone else's sign on my container is recorded with a note when the filter is off")
		void foreignSignIsNoted() {
			List<CaptureRecord> records = capture(linked(shopSign(0, 65, 0, "SomeoneElse", "1", "B 5", "Stone")));

			assertEquals(1, records.size(), "the player opened the container; the sign is still a fact");
			assertTrue(records.get(0).parse().notes().stream().anyMatch(n -> n.contains("not one of your accounts")),
					"notes: " + records.get(0).parse().notes());
		}
	}

	/**
	 * D-36 — and the case that made it necessary is not hypothetical: on 2026-08-12 the
	 * owner opened a shop barrel on a residence whose <b>preview flag</b> lets visitors open its
	 * containers, and the mod recorded another player's item, price and 255 in stock.
	 */
	@Nested
	@DisplayName("Only my own shops are recorded")
	class OnlyMyShops {

		@Test
		@DisplayName("somebody else's shop writes no record at all, and names them instead")
		void foreignShopIsRefused() {
			// The real sign that prompted this, with the owner's name replaced: another player's
			// terracotta, opened through a residence preview flag.
			ContainerCapture.Capture capture = onlyMine(
					linked(shopSign(0, 65, 0, "AnotherPlayer", "1", "B FREE : FREE S", "Red Tcotta")));

			assertEquals(List.of(), capture.records(), "no record — not a record with a note on it");
			assertEquals(List.of("AnotherPlayer"), capture.skippedOwners(), "and the mod can say whose it was");
		}

		@Test
		@DisplayName("my own shop on the same residence is still recorded")
		void myShopIsStillRecorded() {
			ContainerCapture.Capture capture = onlyMine(linked(shopSign(0, 65, 0, ME, "1", "B 5", "Stone")));

			assertEquals(1, capture.records().size());
			assertEquals(List.of(), capture.skippedOwners());
		}

		@Test
		@DisplayName("one barrel, two signs, one of them mine: mine is recorded and theirs is not")
		void mixedContainerKeepsOnlyMine() {
			ContainerCapture.Capture capture = onlyMine(
					linked(shopSign(0, 65, 0, ME, "1", "B 5", "Stone")),
					linked(shopSign(1, 65, 0, "AnotherPlayer", "1", "B 9", "Red Tcotta")));

			assertEquals(1, capture.records().size());
			assertEquals(ME, capture.records().get(0).parse().owner());
			assertEquals(List.of("AnotherPlayer"), capture.skippedOwners());
		}

		@Test
		@DisplayName("a shop sign with no owner on it is not assumed to be mine")
		void anUnsignedShopIsNotMine() {
			// The expensive mistake here would be guessing "probably the player's".
			ContainerCapture.Capture capture = onlyMine(linked(shopSign(0, 65, 0, "", "1", "B 5", "Stone")));

			assertEquals(List.of(), capture.records());
		}

		@Test
		@DisplayName("a container with no shop sign is still silent — refusing is not the same as D-13")
		void noShopSignSaysNothing() {
			ContainerCapture.Capture capture = onlyMine(
					linked(shopSign(0, 65, 0, "Storage", "Spare", "tools", "here")));

			assertEquals(List.of(), capture.records());
			assertEquals(List.of(), capture.skippedOwners(), "nothing to refuse: there was no shop here");
		}

		private ContainerCapture.Capture onlyMine(ContainerCapture.LinkedSign... signs) {
			ContainerCapture.Observation observation = new ContainerCapture.Observation(
					Instant.parse("2026-08-12T02:36:46Z"), ME, "minecraft:town", "utopia", null,
					ContainerCapture.snapshot(new Position(0, 64, 0), "minecraft:barrel", false,
							List.of(new CaptureRecord.ItemStack("minecraft:red_terracotta", "Red Terracotta", 255)),
							27, true, false),
					List.of(signs));

			return ContainerCapture.capture(observation, Set.of(ME), true, null);
		}
	}

	@Nested
	@DisplayName("linkAmbiguous means the priority rule broke a tie (D-17)")
	class Ties {

		@Test
		@DisplayName("a sign with one qualifying container is not ambiguous")
		void singleCandidate() {
			CaptureRecord record = capture(linked(shopSign(0, 65, 0, ME, "1", "B 5", "Stone"))).get(0);

			assertFalse(record.linkAmbiguous());
			assertTrue(record.parse().notes().stream().anyMatch(n -> n.contains("linked to the container below")),
					"the tier belongs in the notes: " + record.parse().notes());
		}

		@Test
		@DisplayName("a sign whose container won over another is flagged and names the loser")
		void tieIsFlagged() {
			CaptureRecord record = capture(new ContainerCapture.LinkedSign(
					shopSign(0, 65, 0, ME, "1", "B 5", "Stone"),
					ShopLink.Tier.BELOW,
					List.of(ShopLink.Tier.EAST))).get(0);

			assertTrue(record.linkAmbiguous(), "a derived priority order deserves an audit flag");
			assertTrue(record.parse().notes().stream().anyMatch(n -> n.contains("east")),
					"the runner-up should be named: " + record.parse().notes());
		}
	}

	@Nested
	@DisplayName("Resolution is wired into the flow (§1 step 5)")
	class Resolving {

		@Test
		@DisplayName("the resolver sees the sign text and the container contents")
		void resolverIsCalled() {
			List<String> seen = new ArrayList<>();
			ContainerCapture.ItemResolver resolver = (itemText, contents) -> {
				seen.add(itemText + " over " + contents.size() + " stack(s)");
				return Resolution.confirmed("Lime Glazed Terracotta");
			};

			CaptureRecord record = capture(resolver,
					linked(shopSign(0, 65, 0, ME, "64", "B 128", "Lime Gl Tcotta"))).get(0);

			assertEquals(List.of("Lime Gl Tcotta over 1 stack(s)"), seen);
			assertNotNull(record.resolve());
			assertEquals(Resolution.Status.CONFIRMED, record.resolve().status());
			assertEquals("Lime Glazed Terracotta", record.resolve().item());
		}
	}

	@Nested
	@DisplayName("The container snapshot (§3)")
	class Snapshot {

		@Test
		@DisplayName("full is derived from the contents, not asserted by the caller")
		void fullIsDerived() {
			assertFalse(snapshotOf(2, 27).full(), "2 stacks in 27 slots is not full");
			assertTrue(snapshotOf(27, 27).full(), "a stack in every slot is full");
		}

		@Test
		@DisplayName("an empty container is not full")
		void emptyIsNotFull() {
			assertFalse(snapshotOf(0, 27).full());
		}

		private CaptureRecord.ContainerSnapshot snapshotOf(int stacks, int slots) {
			List<CaptureRecord.ItemStack> contents = new ArrayList<>();

			for (int i = 0; i < stacks; i++) {
				contents.add(new CaptureRecord.ItemStack("minecraft:stone", "Stone", 64));
			}

			return ContainerCapture.snapshot(new Position(0, 64, 0), "minecraft:chest", false, contents, slots,
					false, false);
		}
	}

	@Test
	@DisplayName("a captured record survives the round trip through the log format")
	void recordRoundTrips() {
		CaptureRecord record = capture(linked(shopSign(0, 65, 0, ME, "1", "B 10K : 1K S", "Dpslt Lapis Ore"))).get(0);
		assertEquals(record, CaptureRecordCodec.fromJsonLine(CaptureRecordCodec.toJsonLine(record)));
	}

	// ---------------------------------------------------------------- fixtures

	private static List<CaptureRecord> capture(ContainerCapture.LinkedSign... signs) {
		return capture(null, signs);
	}

	private static List<CaptureRecord> capture(ContainerCapture.ItemResolver resolver,
			ContainerCapture.LinkedSign... signs) {
		CaptureRecord.ContainerSnapshot container = ContainerCapture.snapshot(
				new Position(0, 64, 0), "minecraft:chest", false,
				List.of(new CaptureRecord.ItemStack("minecraft:lime_glazed_terracotta", "Lime Glazed Terracotta", 64)),
				27, false, false);

		ContainerCapture.Observation observation = new ContainerCapture.Observation(
				Instant.parse("2026-07-26T12:00:00Z"), ME, "minecraft:overworld", null, null,
				container, List.of(signs));

		return ContainerCapture.build(observation, Set.of(ME), resolver);
	}

	/** A sign that linked cleanly: the container sits below it, nothing else qualified. */
	private static ContainerCapture.LinkedSign linked(CaptureRecord.SignSnapshot sign) {
		return new ContainerCapture.LinkedSign(sign, ShopLink.Tier.BELOW, List.of());
	}

	private static CaptureRecord.SignSnapshot shopSign(int x, int y, int z, String... lines) {
		return new CaptureRecord.SignSnapshot(new Position(x, y, z), "minecraft:spruce_wall_sign", "north",
				List.of(lines), null, List.of("", "", "", ""));
	}
}
