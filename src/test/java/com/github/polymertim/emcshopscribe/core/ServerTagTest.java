package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The server half (D-18): the sub-server name EMC writes into the tab-list header. Both
 * accepted samples are the ones 0.7 photographed — research/screenshots/in-game-check-2/.
 */
class ServerTagTest {

	@Test
	@DisplayName("the two observed headers give smp5 and utopia")
	void observedHeaders() {
		assertEquals("smp5", ServerTag.parse("Empire Minecraft » SMP5"));
		assertEquals("utopia", ServerTag.parse("Empire Minecraft » UTOPIA"));
	}

	@Test
	@DisplayName("a multi-line header is searched line by line, and padding does not matter")
	void multiLineHeader() {
		assertEquals("smp9", ServerTag.parse("\n  Empire Minecraft  »  SMP9  \n Welcome back! \n"));
	}

	@Test
	@DisplayName("no header at all — single-player — leaves the tag null")
	void noHeader() {
		assertNull(ServerTag.parse(null));
		assertNull(ServerTag.parse(""));
		assertNull(ServerTag.parse("   "));
	}

	@Test
	@DisplayName("another server's header is not read as an EMC sub-server")
	void foreignHeader() {
		assertNull(ServerTag.parse("Hypothetical Server » LOBBY"));
		assertNull(ServerTag.parse("Empire Minecraft"));
	}

	@Test
	@DisplayName("a segment that is not a bare name is refused rather than guessed at")
	void unmatchedSegment() {
		assertNull(ServerTag.parse("Empire Minecraft » Welcome to the Empire!"));
		assertNull(ServerTag.parse("Empire Minecraft » "));
		assertNull(ServerTag.parse("Empire Minecraft » smp5.empireminecraft.com"));
	}

	@Test
	@DisplayName("the last segment wins, so extra decoration ahead of it is harmless")
	void lastSegmentWins() {
		assertEquals("smp2", ServerTag.parse("Empire Minecraft » Town » SMP2"));
	}
}
