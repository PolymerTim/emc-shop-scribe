package com.github.polymertim.emcshopscribe.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * One area scan (Mode 2, D-47): the rule for which signs may be read, and the memory of what this
 * scan has already recorded.
 *
 * <p><b>What may be read:</b> a sign inside a 13x13x13 cube centred on the block the player occupies,
 * and in the plot the player is standing on. The two limits do different jobs: the cube is how far a
 * scan reaches, the plot is whose property it reads. {@link #RANGE} is a constant rather than a
 * setting because it is the condition the scan exists under, and a limit a config file could raise
 * would be a promise rather than a property of the build (D-26).
 *
 * <p><b>What is recorded:</b> shop signs only, sign only, whoever owns them. CHOOSE signs are shops
 * too and are recorded with no item, since what they sell lives in a dialog (D-52). Anything else is
 * counted and forgotten, so the mod has no memory of other signs' text. Stock is never involved; container
 * capture stays own-shops-only under D-36.
 *
 * <p>A sign that does not read as a shop is deliberately looked at again next time: it may be one
 * being written, or one whose text had not arrived yet, and only a recorded shop is finished with.
 *
 * <p><b>Tags reach back (D-51).</b> Signs are read the moment a player steps onto a plot, before anyone
 * could have typed {@code /res info}, so a sign read untagged waits here until that plot's residence is
 * known. It is then written again with the tag and its original timestamp; the log stays append-only
 * and the export takes the later line.
 */
public final class AreaScan {

	/** How far a scan reaches on each axis: 6 either side of the player's block. */
	public static final int RANGE = 6;

	/** What is true of every sign read in one look around. */
	public record Observation(Instant ts, String account, String dim, String server,
			TownGrid.Plot plot, CaptureRecord.Residence res) {
	}

	private record SignKey(String dim, String server, Position pos) {
	}

	private final String id;
	private final Set<SignKey> recorded = new HashSet<>();
	private final Set<SignKey> others = new HashSet<>();
	private final Map<TownGrid.Plot, List<CaptureRecord>> untagged = new HashMap<>();

	/** @param id written into every record, so one scan's records can be told apart in the log */
	public AreaScan(String id) {
		this.id = id;
	}

	/** {@return whether this sign is within the cube} Cube distance, not straight-line: see D-47. */
	public static boolean inReach(Position player, Position sign) {
		return Math.abs(sign.x() - player.x()) <= RANGE
				&& Math.abs(sign.y() - player.y()) <= RANGE
				&& Math.abs(sign.z() - player.z()) <= RANGE;
	}

	/** {@return whether a scan may read this sign from where the player stands} */
	public static boolean readable(TownGrid.Plot plot, Position player, Position sign) {
		return plot != null
				&& plot.contains(player.x(), player.z())
				&& plot.contains(sign.x(), sign.z())
				&& inReach(player, sign);
	}

	/**
	 * {@return the record to write for this sign, or empty when there is nothing new to write}
	 *
	 * @param resolver names the item from the sign's text alone; there is no container to learn from
	 */
	public Optional<CaptureRecord> offer(Observation obs, CaptureRecord.SignSnapshot sign,
			ContainerCapture.ItemResolver resolver) {
		SignKey key = new SignKey(obs.dim(), obs.server(), sign.pos());

		if (recorded.contains(key)) {
			return Optional.empty();
		}

		ParsedSign parsed = ShopSignParser.parse(sign.toSignInput());

		boolean shop = parsed.kind() == ParsedSign.Kind.SHOP;

		if (!shop && parsed.kind() != ParsedSign.Kind.CHOOSE) {
			others.add(key);
			return Optional.empty();
		}

		others.remove(key);
		recorded.add(key);

		CaptureRecord record = new CaptureRecord(
				obs.ts(),
				CaptureRecord.Mode.SCAN,
				obs.account(),
				obs.dim(),
				obs.server(),
				obs.res(),
				sign,
				parsed,
				resolver == null || !shop ? null : resolver.resolve(parsed.itemText(), List.of()),
				null,
				false,
				id);

		if (obs.res() == null) {
			untagged.computeIfAbsent(obs.plot(), plot -> new ArrayList<>()).add(record);
		}

		return Optional.of(record);
	}

	/**
	 * {@return new records for the waiting signs whose plot now has a residence}
	 *
	 * @param residenceOn what is known about a plot, or null when nothing is yet
	 */
	public List<CaptureRecord> backfill(Function<TownGrid.Plot, CaptureRecord.Residence> residenceOn) {
		List<CaptureRecord> tagged = new ArrayList<>();
		Iterator<Map.Entry<TownGrid.Plot, List<CaptureRecord>>> waiting = untagged.entrySet().iterator();

		while (waiting.hasNext()) {
			Map.Entry<TownGrid.Plot, List<CaptureRecord>> entry = waiting.next();
			CaptureRecord.Residence res = residenceOn.apply(entry.getKey());

			if (res != null) {
				for (CaptureRecord r : entry.getValue()) {
					tagged.add(new CaptureRecord(r.ts(), r.mode(), r.account(), r.dim(), r.server(), res, r.sign(),
							r.parse(), r.resolve(), r.container(), r.linkAmbiguous(), r.scanId()));
				}

				waiting.remove();
			}
		}

		return tagged;
	}

	/** {@return how many shop signs this scan has recorded} */
	public int shopSigns() {
		return recorded.size();
	}

	/** {@return how many other signs it passed over, a count and nothing more} */
	public int otherSigns() {
		return others.size();
	}
}
