package com.github.polymertim.emcshopscribe.core;

import java.util.Locale;
import java.util.Set;

/**
 * "Is this my shop?" — one rule, in one place, because two places would eventually disagree and the
 * disagreement would be a policy bug rather than a cosmetic one (D-36).
 *
 * <p>The answer is read off <b>the sign's owner line</b>, and deliberately not from the residence
 * the capture was tagged with. EMC writes the owner on every shop sign, so it is always there; the
 * residence tag is only as good as the last {@code /res info} the player happened to run, and the
 * real capture that made this class necessary — another player's barrel, seen through a residence
 * preview flag on 2026-08-12 — carried {@code res: null}. A guard keyed on the residence would have
 * let that one through.
 *
 * <p>An <b>empty</b> account set means "no account is known", and then nothing is filtered: at
 * capture time the set always holds at least the logged-in name (see {@code Config.accountsFor}),
 * so an empty set only happens in tests and in an export built with no login at all — where
 * refusing everything would be worse than saying nothing.
 */
public final class Ownership {

	private Ownership() {
	}

	/**
	 * {@return whether a sign owned by {@code owner} belongs to this player}
	 *
	 * <p>Case-insensitive; a null or blank owner is <b>not</b> the player's, because a shop sign that
	 * does not say who owns it is precisely the case where guessing "probably mine" would be the
	 * expensive mistake.
	 */
	public static boolean isMine(String owner, Set<String> accounts) {
		if (accounts == null || accounts.isEmpty()) {
			return true;
		}

		if (owner == null || owner.isBlank()) {
			return false;
		}

		String lowered = owner.trim().toLowerCase(Locale.ROOT);

		for (String account : accounts) {
			if (account != null && account.trim().toLowerCase(Locale.ROOT).equals(lowered)) {
				return true;
			}
		}

		return false;
	}
}
