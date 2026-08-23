package com.github.polymertim.emcshopscribe.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Mode 1's decision, kept out of the game tree so it can be tested without launching Minecraft
 * (docs/specs/capture-and-export.md §1–2). The {@code …mod} side observes — which container, what
 * was inside it, which signs link to it by EMC's rule ({@link ShopLink}) — and hands the observation
 * here; this class decides whether any of it is a shop worth recording, and shapes the records.
 *
 * <p>The rule that gives this class its reason to exist is <b>D-13: no shop sign ⇒ no record</b>.
 * Opening a container with no shop sign on it must leave no trace at all, so the "should we write
 * anything?" question is answered by a pure function with tests rather than by a condition buried
 * in an event handler.
 *
 * <p><b>One record per linked sign</b> (D-19, 2026-07-26). A container may legitimately carry
 * several shop signs — one barrel selling two items out of one shared inventory is ordinary EMC shop
 * design — so this returns a list, not a choice. Each record carries the same container snapshot and
 * its own sign, parse and resolution; the export keys on the pair and counts the resolved item, so
 * nothing is double-counted.
 */
public final class ContainerCapture {

	private ContainerCapture() {
	}

	/**
	 * A shop sign that EMC's rule says sells from this container, as the game side resolved it.
	 *
	 * @param tier      the tier the sign found the container in
	 * @param runnersUp the tiers the priority rule beat, if it had to choose at all
	 */
	public record LinkedSign(CaptureRecord.SignSnapshot sign, ShopLink.Tier tier, List<ShopLink.Tier> runnersUp) {

		public LinkedSign {
			runnersUp = List.copyOf(runnersUp);
		}

		public static LinkedSign of(CaptureRecord.SignSnapshot sign, ShopLink.Link link) {
			return new LinkedSign(sign, link.tier(), link.runnersUp());
		}
	}

	/**
	 * One container-open as the game side saw it, before any judgement is applied.
	 * {@code linkedSigns} have passed the geometry test (§2) but not the grammar one — deciding
	 * which of them is a shop sign at all is this class's job.
	 */
	public record Observation(
			Instant ts,
			String account,
			String dim,
			String server,
			CaptureRecord.Residence res,
			CaptureRecord.ContainerSnapshot container,
			List<LinkedSign> linkedSigns) {
	}

	/** Resolves a sign's item text, given what the linked container actually holds (§1 step 5). */
	@FunctionalInterface
	public interface ItemResolver {
		Resolution resolve(String itemText, List<CaptureRecord.ItemStack> contents);
	}

	/**
	 * Builds the container snapshot, deriving the {@code full} flag from the contents rather than
	 * asking the caller to compute it: {@code contents} holds one entry per non-empty slot, so a
	 * container is full exactly when it has an entry for every slot (§3).
	 */
	public static CaptureRecord.ContainerSnapshot snapshot(Position pos, String type, boolean doubleChest,
			List<CaptureRecord.ItemStack> contents, int slots, boolean feeder, boolean drain) {
		boolean full = slots > 0 && contents.size() >= slots;
		return new CaptureRecord.ContainerSnapshot(pos, type, doubleChest, List.copyOf(contents), slots, full,
				feeder, drain);
	}

	/**
	 * What one container-open produced: the records to write, and the shops it refused to write.
	 *
	 * @param skippedOwners the owners of shop signs left unrecorded because they are not the
	 *                      player's (D-36). Returned rather than swallowed so the mod can say so:
	 *                      a container that opens, holds a shop, and produces nothing would
	 *                      otherwise look exactly like a mod that had stopped working
	 */
	public record Capture(List<CaptureRecord> records, List<String> skippedOwners) {

		public Capture {
			records = List.copyOf(records);
			skippedOwners = List.copyOf(skippedOwners);
		}
	}

	/** {@return the records only} The shape most callers and every test want. */
	public static List<CaptureRecord> build(Observation obs, Set<String> myAccounts, ItemResolver resolver) {
		return capture(obs, myAccounts, false, resolver).records();
	}

	/**
	 * {@return the records this container-open should append to the log — empty when it should leave
	 * no trace}
	 *
	 * <p>Empty — meaning the caller writes nothing, counts nothing and forgets the contents — when
	 * no linked sign parses as a shop sign (D-13). A {@code ## PENDING ##} sign counts as no shop
	 * sign: it is a shop mid-creation and carries no prices yet, so there is nothing worth recording
	 * until the server finalizes it and the player opens the container again.
	 *
	 * <p>Otherwise one record per shop sign, in position order. {@code linkAmbiguous} marks only the
	 * signs whose container was chosen by the priority rule over another candidate (D-17) — several
	 * signs on one container is not ambiguity.
	 *
	 * <p><b>{@code onlyMyShops} is the one filter that drops a shop rather than annotating it</b>
	 * (D-36, 2026-08-12). A sign owned by another account used to be recorded with a note, on the
	 * reasoning that the player opened the container either way. That reasoning held right up until
	 * a residence with EMC's <b>preview flag</b> set was found to open its containers to visitors:
	 * the mod then recorded a stranger's barrel — item, price, 255 in stock — and the note it wrote
	 * about the sign not being the player's was the only thing standing between that and an ordinary
	 * capture. The permission this mod runs under is about "one of my own shop containers" (D-28),
	 * so the sign's owner now decides whether there is a record at all.
	 */
	public static List<CaptureRecord> build(Observation obs, Set<String> myAccounts, boolean onlyMyShops,
			ItemResolver resolver) {
		return capture(obs, myAccounts, onlyMyShops, resolver).records();
	}

	/** {@return the records and what was refused} — see {@link #build(Observation, Set, boolean, ItemResolver)}. */
	public static Capture capture(Observation obs, Set<String> myAccounts, boolean onlyMyShops,
			ItemResolver resolver) {
		List<Candidate> shops = new ArrayList<>();
		List<String> skipped = new ArrayList<>();

		for (LinkedSign linked : obs.linkedSigns()) {
			ParsedSign parsed = ShopSignParser.parse(linked.sign().toSignInput());

			if (parsed.kind() != ParsedSign.Kind.SHOP) {
				continue;
			}

			if (onlyMyShops && !Ownership.isMine(parsed.owner(), myAccounts)) {
				skipped.add(parsed.owner() == null || parsed.owner().isBlank() ? "someone else" : parsed.owner());
				continue;
			}

			shops.add(new Candidate(linked, parsed));
		}

		if (shops.isEmpty()) {
			return new Capture(List.of(), skipped);
		}

		shops.sort(Comparator.comparing(c -> c.linked().sign().pos(),
				Comparator.comparingInt(Position::y).thenComparingInt(Position::x).thenComparingInt(Position::z)));

		List<CaptureRecord> records = new ArrayList<>(shops.size());

		for (Candidate candidate : shops) {
			records.add(record(obs, candidate, shops.size(), myAccounts, resolver));
		}

		return new Capture(records, skipped);
	}

	private static CaptureRecord record(Observation obs, Candidate candidate, int shopCount, Set<String> mine,
			ItemResolver resolver) {
		LinkedSign linked = candidate.linked();
		ParsedSign parsed = candidate.parsed();
		List<String> notes = new ArrayList<>(parsed.notes());

		if (linked.tier() != null) {
			notes.add("linked to the container " + where(linked.tier()));
		}
		if (!linked.runnersUp().isEmpty()) {
			notes.add("EMC's priority rule picked it over the container " + tierList(linked.runnersUp())
					+ " — verify this one if the stock looks wrong");
		}
		if (shopCount > 1) {
			notes.add("one of " + shopCount + " shop signs selling from this container");
		}
		// Only worth saying when there is a name to say: a sign with no owner line is a different
		// problem, and the parser has already noted that one.
		if (parsed.owner() != null && !Ownership.isMine(parsed.owner(), mine)) {
			notes.add("sign owner " + parsed.owner() + " is not one of your accounts");
		}

		ParsedSign annotated = new ParsedSign(parsed.kind(), parsed.owner(), parsed.lotQty(), parsed.buy(),
				parsed.sell(), parsed.itemText(), List.copyOf(notes));

		Resolution resolution = resolver == null
				? null
				: resolver.resolve(parsed.itemText(), obs.container() == null ? List.of() : obs.container().contents());

		return new CaptureRecord(
				obs.ts(),
				CaptureRecord.Mode.CONTAINER,
				obs.account(),
				obs.dim(),
				obs.server(),
				obs.res(),
				linked.sign(),
				annotated,
				resolution,
				obs.container(),
				!linked.runnersUp().isEmpty(),
				null);
	}

	/** Reads as a place in a sentence: "linked to the container <b>below the sign</b>". */
	private static String where(ShopLink.Tier tier) {
		return switch (tier) {
			case BELOW -> "below the sign";
			case ATTACHED -> "the sign hangs on";
			case ABOVE -> "above the sign";
			default -> tier.name().toLowerCase(Locale.ROOT) + " of the sign";
		};
	}

	private static String tierList(List<ShopLink.Tier> tiers) {
		List<String> names = new ArrayList<>(tiers.size());

		for (ShopLink.Tier tier : tiers) {
			names.add(where(tier));
		}

		return String.join(", and the one ", names);
	}

	private record Candidate(LinkedSign linked, ParsedSign parsed) {
	}
}
