package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What one {@code /scribe export} covers (D-32). The shape to keep in mind throughout is
 * the owner's real one: a stocktaking lap of 224 shops in about twelve minutes, run roughly monthly,
 * with several {@code /scribe on|off} cycles inside the one lap.
 */
class ExportScopeTest {

	private static final Instant LAUNCH = Instant.parse("2026-08-11T20:00:00Z");

	@Test
	@DisplayName("the default is this client session — every capture since Minecraft started")
	void sessionIsTheDefault() {
		List<CaptureRecord> log = new ArrayList<>();
		log.addAll(lap(LAUNCH.minus(Duration.ofDays(30)), 5));   // last month's lap
		log.addAll(lap(LAUNCH.plusSeconds(120), 4));             // this session's

		ExportScope.Scope scope = ExportScope.session(log, LAUNCH);

		assertEquals(ExportScope.Kind.SESSION, scope.kind());
		assertEquals(LAUNCH, scope.since());
		assertTrue(scope.what().contains("since Minecraft started"), scope.what());
	}

	@Test
	@DisplayName("an on/off cycle inside one lap does not split it — the whole session is one export")
	void onOffCyclesDoNotSplitTheSession() {
		// The failure "since the last /scribe on" would have had: the owner's first real walk had
		// several on/off cycles inside one lap, so that rule exports the last fragment of it.
		List<CaptureRecord> log = new ArrayList<>();
		log.addAll(lap(LAUNCH.plusSeconds(60), 100));
		log.addAll(lap(LAUNCH.plusSeconds(400), 124));

		ExportScope.Scope scope = ExportScope.session(log, LAUNCH);

		assertEquals(LAUNCH, scope.since(), "the cutoff is the launch, so both stretches are inside it");
		assertEquals(224, inScope(log, scope), "all 224 shops, not the 124 after the last switch-on");
	}

	@Test
	@DisplayName("nothing captured this session falls back to the most recent lap, and says which")
	void fallsBackToTheLastLap() {
		// Walked the shop yesterday, quit, and opened the game today to do the import.
		List<CaptureRecord> log = new ArrayList<>(lap(LAUNCH.minus(Duration.ofDays(1)), 12));

		ExportScope.Scope scope = ExportScope.session(log, LAUNCH);

		assertEquals(ExportScope.Kind.LAP, scope.kind());
		assertEquals(12, inScope(log, scope), "the whole lap, not a fragment of it");
		assertTrue(scope.what().contains("10 Aug 2026"), scope.what());
	}

	@Test
	@DisplayName("the lap fallback stops at the first long gap: last month's walk is a different lap")
	void theLapFallbackStopsAtTheGap() {
		List<CaptureRecord> log = new ArrayList<>();
		log.addAll(lap(LAUNCH.minus(Duration.ofDays(31)), 200));
		log.addAll(lap(LAUNCH.minus(Duration.ofDays(1)), 224));

		ExportScope.Scope scope = ExportScope.session(log, LAUNCH);

		assertEquals(224, inScope(log, scope), "only the newest lap");
	}

	@Test
	@DisplayName("a pause inside a lap shorter than the gap keeps it one lap")
	void aShortPauseKeepsOneLap() {
		// A meal, a phone call: the failure that costs something is splitting one lap in two, so the
		// threshold is deliberately far longer than any interruption inside one.
		List<CaptureRecord> log = new ArrayList<>();
		log.addAll(lap(LAUNCH.minus(Duration.ofDays(1)), 100));
		log.addAll(lap(LAUNCH.minus(Duration.ofDays(1)).plus(Duration.ofHours(2)), 124));

		ExportScope.Scope scope = ExportScope.session(log, LAUNCH);

		assertEquals(224, inScope(log, scope));
	}

	@Test
	@DisplayName("an empty log has no lap to find and covers everything, rather than nothing")
	void emptyLogCoversEverything() {
		ExportScope.Scope scope = ExportScope.session(List.of(), LAUNCH);

		assertEquals(ExportScope.Kind.EVERYTHING, scope.kind());
		assertNull(scope.since());
	}

	@Test
	@DisplayName("the explicit windows: all of it, or the last N days")
	void explicitWindows() {
		assertNull(ExportScope.everything().since());

		ExportScope.Scope days = ExportScope.lastDays(90, LAUNCH);
		assertEquals(ExportScope.Kind.DAYS, days.kind());
		assertEquals(LAUNCH.minus(Duration.ofDays(90)), days.since());
		assertTrue(days.what().contains("90 days"), days.what());

		assertEquals(ExportScope.Kind.EVERYTHING, ExportScope.lastDays(0, LAUNCH).kind(),
				"0 days is how the old settings file spelled 'keep everything'");
	}

	@Test
	@DisplayName("the scope does not depend on the log being in order")
	void orderDoesNotMatter() {
		List<CaptureRecord> log = new ArrayList<>();
		log.addAll(lap(LAUNCH.minus(Duration.ofDays(1)), 3));
		log.addAll(lap(LAUNCH.minus(Duration.ofDays(31)), 3));   // older lap, written later

		ExportScope.Scope scope = ExportScope.session(log, LAUNCH);

		assertEquals(3, inScope(log, scope));
	}

	// ---------------------------------------------------------------- fixtures

	/** {@code count} captures a few seconds apart, the pace of a real stocktaking walk. */
	private static List<CaptureRecord> lap(Instant start, int count) {
		List<CaptureRecord> records = new ArrayList<>(count);

		for (int i = 0; i < count; i++) {
			records.add(at(start.plusSeconds(3L * i)));
		}

		return records;
	}

	private static long inScope(List<CaptureRecord> log, ExportScope.Scope scope) {
		return log.stream().filter(r -> scope.since() == null || !r.ts().isBefore(scope.since())).count();
	}

	private static CaptureRecord at(Instant ts) {
		return new CaptureRecord(ts, CaptureRecord.Mode.CONTAINER, "FierendenMDS", "minecraft:overworld", null,
				null, null, null, null, null, false, null);
	}
}
