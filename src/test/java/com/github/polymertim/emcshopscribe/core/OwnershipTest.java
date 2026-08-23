package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The one rule behind both the capture filter and the export filter (D-36). Small, but it is the
 * rule that decides whether another player's stock ends up in a file, so every edge of it is worth
 * pinning down.
 */
class OwnershipTest {

	private static final Set<String> ACCOUNTS = Set.of("fierendenmds", "altaccount");

	@Test
	@DisplayName("my own accounts are mine, whatever the case on the sign")
	void myAccountsAreMine() {
		assertTrue(Ownership.isMine("FierendenMDS", ACCOUNTS));
		assertTrue(Ownership.isMine("fierendenmds", ACCOUNTS));
		assertTrue(Ownership.isMine("ALTACCOUNT", ACCOUNTS));
		assertTrue(Ownership.isMine("  FierendenMDS  ", ACCOUNTS), "EMC pads nothing, but a config file might");
	}

	@Test
	@DisplayName("anybody else is not")
	void othersAreNot() {
		assertFalse(Ownership.isMine("AnotherPlayer", ACCOUNTS));
		assertFalse(Ownership.isMine("FierendenMDS2", ACCOUNTS), "a name that starts the same is a different player");
	}

	@Test
	@DisplayName("a sign with no owner is not mine — the expensive guess is the other way")
	void noOwnerIsNotMine() {
		assertFalse(Ownership.isMine(null, ACCOUNTS));
		assertFalse(Ownership.isMine("", ACCOUNTS));
		assertFalse(Ownership.isMine("   ", ACCOUNTS));
	}

	@Test
	@DisplayName("no accounts known means no filtering, rather than refusing everything")
	void noAccountsMeansNoFilter() {
		assertTrue(Ownership.isMine("AnotherPlayer", Set.of()));
		assertTrue(Ownership.isMine(null, Set.of()));
		assertTrue(Ownership.isMine("AnotherPlayer", null));
	}

	@Test
	@DisplayName("the accounts the config hands over are already the player's own login plus the list")
	void configSuppliesTheSet() {
		Config config = new Config(List.of("AltAccount"), "", true, false, true, true, 32, true, 30);
		Set<String> accounts = config.accountsFor("FierendenMDS");

		assertTrue(Ownership.isMine("FierendenMDS", accounts), "your own login is always yours");
		assertTrue(Ownership.isMine("AltAccount", accounts), "and so is the household's other account");
		assertFalse(Ownership.isMine("AnotherPlayer", accounts));
	}
}
