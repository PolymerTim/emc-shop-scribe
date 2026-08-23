package com.github.polymertim.emcshopscribe.mod;

import java.time.Instant;

/**
 * Whether the mod is recording right now (D-14, D-15).
 *
 * <p>Recording starts <b>off</b> and the player switches it on for a shop-keeping session. The
 * state lives here and nowhere else: it is never written to disk and has no config key, so it
 * survives EMC server hops — the client process lives through them — and resets to off whenever
 * Minecraft is relaunched. "Off at install" and "off at every launch" are therefore the same fact,
 * and yesterday's forgotten switch can never still be on today.
 *
 * <p>While off, nothing is remembered: no container position is cached, no contents are held, and
 * no file is written or created. A container opened while off cannot be captured retroactively.
 */
public final class RecordingState {

	/**
	 * When this client session began — the moment the class was first touched, which is mod
	 * initialization.
	 *
	 * <p>It is here rather than anywhere else because it is the same fact the switch above is scoped
	 * by (D-15): one launch, one session. The export uses it as its default range (D-32) —
	 * "everything I captured since I started the game" is a stocktaking lap without needing a
	 * heuristic to find one.
	 */
	private static final Instant SESSION_START = Instant.now();

	private static volatile boolean on;
	private static volatile int captures;

	private RecordingState() {
	}

	/** {@return the moment this client session began} */
	public static Instant sessionStart() {
		return SESSION_START;
	}

	public static boolean isOn() {
		return on;
	}

	/** {@return true when this actually changed the state} */
	public static boolean set(boolean recording) {
		if (on == recording) {
			return false;
		}

		on = recording;
		return true;
	}

	/** Captures written since the switch was last turned on — the session counter for {@code /scribe status}. */
	public static int captures() {
		return captures;
	}

	public static void countCapture() {
		captures++;
	}

	/** Called when a fresh client session begins; the counter is per-session, like the state. */
	public static void resetCaptures() {
		captures = 0;
	}
}
