package com.github.polymertim.emcshopscribe.core;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * How much of the capture log an export covers (D-32).
 *
 * <p><b>The export's unit is a stocktaking session, not a window of days.</b> ShopScribe takes a
 * point-in-time inventory of the containers you actually checked and hands it to EMC Shopkeeper,
 * which is the program that maintains an inventory over time. An age filter — "drop anything not
 * seen in 30 days" — answers a question nobody is asking, and it had a quiet failure mode: with a
 * monthly stocktaking lap and a 30-day default, a lap run a few days late silently drops rows from
 * the CSV and the owner finds out months later.
 *
 * <p>So the default is <b>this client session</b>: every capture since Minecraft started. That needs
 * no heuristic and it matches the recording switch exactly, since D-15 already scopes that the same
 * way — one launch, one session, reset by a relaunch. Deliberately <i>not</i> "since the last
 * {@code /scribe on}": the owner's own first walk had several on/off cycles inside one lap, so that
 * rule would export a fragment of it.
 *
 * <p><b>The fallback matters as much as the default.</b> Exporting after a relaunch — which is what
 * happens when someone walks the shop, quits, and opens the game the next day to import — would
 * otherwise produce an empty file. When this session captured nothing, the scope becomes the
 * <b>most recent lap</b>: the newest run of captures with no {@link #LAP_GAP}-sized quiet stretch in
 * it. That is a heuristic, so it is only ever the fallback, and the export says out loud which of
 * the two it used.
 *
 * <p>Pure arithmetic over timestamps — no Minecraft, no files, no clock of its own.
 */
public final class ExportScope {

	/**
	 * The quiet stretch that separates one stocktaking lap from the next.
	 *
	 * <p>Six hours, chosen from the measured shape of a real lap rather than from taste: the owner
	 * walks 224 shops in about twelve minutes, roughly monthly. The failure that costs something is
	 * splitting <b>one</b> lap in two, because that silently drops rows — so the threshold wants to be
	 * far longer than any interruption inside a lap (a meal, a phone call) and far shorter than the
	 * gap between laps (weeks). Six hours is comfortably both. Merging two laps run on the same day is
	 * the harmless direction: the latest capture of each shop wins anyway (D-22).
	 */
	public static final Duration LAP_GAP = Duration.ofHours(6);

	private static final DateTimeFormatter DAY =
			DateTimeFormatter.ofPattern("d MMM uuuu").withZone(ZoneOffset.UTC);

	/** Which of the four scopes an export ran with — the export says so, so it can be checked. */
	public enum Kind { SESSION, LAP, DAYS, EVERYTHING }

	/**
	 * @param since the earliest capture the export includes, or null for the whole log
	 * @param what  what this covered, in the words the player is told — "this session's captures"
	 */
	public record Scope(Instant since, Kind kind, String what) {
	}

	private ExportScope() {
	}

	/**
	 * {@return the default scope: this client session, or the most recent lap when it captured
	 * nothing}
	 *
	 * @param sessionStart when this client session began; null falls straight through to the lap
	 *                     search, which is what a caller with no clock of its own should get
	 */
	public static Scope session(List<CaptureRecord> records, Instant sessionStart) {
		if (sessionStart != null && hasCaptureSince(records, sessionStart)) {
			return new Scope(sessionStart, Kind.SESSION, "everything captured since Minecraft started");
		}

		return lastLap(records);
	}

	/**
	 * {@return the newest run of captures with no quiet stretch longer than {@link #LAP_GAP} in it}
	 *
	 * <p>Walks back from the newest capture and stops at the first gap, so a lap that straddles
	 * midnight or a relaunch is still one lap. An empty log has no lap and covers everything, which
	 * keeps "there is nothing to export" a matter for the caller rather than a scope with no captures
	 * in it.
	 */
	public static Scope lastLap(List<CaptureRecord> records) {
		List<Instant> times = timestamps(records);

		if (times.isEmpty()) {
			return everything();
		}

		Instant start = times.get(times.size() - 1);

		for (int i = times.size() - 1; i > 0; i--) {
			if (Duration.between(times.get(i - 1), times.get(i)).compareTo(LAP_GAP) > 0) {
				break;
			}

			start = times.get(i - 1);
		}

		return new Scope(start, Kind.LAP, "the most recent stocktaking lap (" + DAY.format(start) + ")");
	}

	/** {@return the explicit wider window} A number of days, the old {@code stalenessDays} shape. */
	public static Scope lastDays(int days, Instant now) {
		if (days <= 0 || now == null) {
			return everything();
		}

		return new Scope(now.minus(Duration.ofDays(days)), Kind.DAYS,
				"the last " + days + (days == 1 ? " day" : " days"));
	}

	public static Scope everything() {
		return new Scope(null, Kind.EVERYTHING, "every capture in the log");
	}

	private static boolean hasCaptureSince(List<CaptureRecord> records, Instant since) {
		for (CaptureRecord record : records) {
			if (record != null && record.ts() != null && !record.ts().isBefore(since)) {
				return true;
			}
		}

		return false;
	}

	/** Sorted ascending: the log is written in order, but a scope must not depend on that. */
	private static List<Instant> timestamps(List<CaptureRecord> records) {
		List<Instant> times = new ArrayList<>(records.size());

		for (CaptureRecord record : records) {
			if (record != null && record.ts() != null) {
				times.add(record.ts());
			}
		}

		Collections.sort(times);
		return times;
	}
}
