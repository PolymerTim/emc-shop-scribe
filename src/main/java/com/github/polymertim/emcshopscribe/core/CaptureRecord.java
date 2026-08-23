package com.github.polymertim.emcshopscribe.core;

import java.time.Instant;
import java.util.List;

/**
 * One captured shop — the unit of the append-only log (docs/specs/capture-and-export.md §4,
 * schema v1). The log is the source of truth and exports are derived views (D-08), so a record
 * keeps everything observed at capture time, including the raw sign lines that produced the
 * parse: a later schema or a smarter resolver can be re-run over old records.
 *
 * <p>Nullable by design: {@code server} (read from EMC's tab-list header when it is there — D-18;
 * null in single-player and whenever the header does not match), {@code res} (only known after the
 * player runs {@code /res info}), {@code container} (null for Mode 2 scan records), {@code scanId}
 * (groups one scan's records).
 */
public record CaptureRecord(
		Instant ts,
		Mode mode,
		String account,
		String dim,
		String server,
		Residence res,
		SignSnapshot sign,
		ParsedSign parse,
		Resolution resolve,
		ContainerSnapshot container,
		boolean linkAmbiguous,
		String scanId) {

	/** Bump only on a breaking change; readers refuse versions they don't know (D-08). */
	public static final int SCHEMA_VERSION = 1;

	public enum Mode { CONTAINER, SCAN }

	/** Residence tagging from the passively-parsed {@code /res info} chat block (§5). */
	public record Residence(String name, String owner, Integer address) {
	}

	/**
	 * The sign as read. {@code frontRuns} carries the per-line styled runs — the buy-green /
	 * sell-red evidence — and may be null when a capture path has no style information.
	 */
	public record SignSnapshot(Position pos, String block, String facing,
			List<String> frontPlain, List<List<StyledRun>> frontRuns, List<String> backPlain) {

		/** The parser's view of this sign; the log stores what was read, the parser reads it back. */
		public SignInput toSignInput() {
			return new SignInput(frontPlain, frontRuns, backPlain);
		}
	}

	/** The linked container and its stock at capture time (Mode 1 only; §1, §3). */
	public record ContainerSnapshot(Position pos, String type, boolean doubleChest,
			List<ItemStack> contents, int slots, boolean full, boolean feeder, boolean drain) {
	}

	/** One stack in a container: {@code name} is the catalog display name when known, else null. */
	public record ItemStack(String id, String name, int count) {
	}
}
