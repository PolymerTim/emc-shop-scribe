package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The residence half: EMC's {@code /res info} block, read off chat as it scrolls past
 * (docs/specs/capture-and-export.md §5; the verbatim format is research/sign-ground-truth.md D3).
 */
class ResidenceChatTest {

	/** The owner's own residence, exactly as EMC printed it on 2026-07-19. */
	private static final String[] REAL_BLOCK = {
			"~~  Residence Info  ~~",
			"Residence: FierendenMDS-2",
			"Owner: FierendenMDS",
			"Address: 5496",
			"Derelict Status: In 30 days",
			"Area Flags: -container{+preview|-lectern}, +move, -use",
			"Your Flags: none",
			"Player Flags: AltAccount, AltAccount2",
	};

	private final ResidenceChat reader = new ResidenceChat();

	/** {@return the residence the given lines produced, or null} */
	private CaptureRecord.Residence feed(String... lines) {
		CaptureRecord.Residence found = null;

		for (String line : lines) {
			Optional<CaptureRecord.Residence> result = reader.accept(line);

			if (result.isPresent()) {
				found = result.get();
			}
		}

		return found;
	}

	@Test
	@DisplayName("the real /res info block yields name, owner and address")
	void readsTheRealBlock() {
		CaptureRecord.Residence res = feed(REAL_BLOCK);

		assertEquals("FierendenMDS-2", res.name());
		assertEquals("FierendenMDS", res.owner());
		assertEquals(5496, res.address());
	}

	@Test
	@DisplayName("the header is matched by its words, not its decoration")
	void headerDecorationVaries() {
		assertEquals("FierendenMDS-2",
				feed("---  Residence Info  ---", "Residence: FierendenMDS-2", "Owner: X", "Address: 1").name());
	}

	@Test
	@DisplayName("without the header, chat that looks like a residence block is ignored")
	void headerIsRequired() {
		assertNull(feed("Residence: NotMine", "Owner: SomebodyElse", "Address: 1"));
	}

	@Test
	@DisplayName("a block interrupted by ordinary chat still gives up what it had")
	void partialBlockIsKept() {
		CaptureRecord.Residence res = feed(
				"~~  Residence Info  ~~",
				"Residence: FierendenMDS-2",
				"Owner: FierendenMDS",
				"<SomePlayer> hey are you selling lapis?");

		assertEquals("FierendenMDS-2", res.name());
		assertEquals("FierendenMDS", res.owner());
		assertNull(res.address(), "the block never got as far as the address");
	}

	@Test
	@DisplayName("a second /res info replaces the first")
	void laterBlockWins() {
		feed(REAL_BLOCK);
		CaptureRecord.Residence res = feed(
				"~~  Residence Info  ~~",
				"Residence: FierendenMDS-3",
				"Owner: FierendenMDS",
				"Address: 6001");

		assertEquals("FierendenMDS-3", res.name());
		assertEquals(6001, res.address());
	}

	@Test
	@DisplayName("EMC's trailing lines are read past, not recorded")
	void trailingLinesAreIgnored() {
		// The block completes at the address line, so the flag lines below it fall outside a block
		// entirely — the mod keeps no memory of who holds flags on the residence.
		feed(REAL_BLOCK);

		assertTrue(reader.flush().isEmpty());
	}

	@Test
	@DisplayName("standing in a sub-zone, the residence is the part before the dot (D-52)")
	void subZoneIsItsResidence() {
		CaptureRecord.Residence res = feed("---  Residence Info  ---", "Residence: Example-2.Storage",
				"Owner: Example", "Address: 5716");

		assertEquals("Example-2", res.name());
		assertEquals(5716, res.address());
	}

	@Test
	@DisplayName("an unfinished block can be flushed when the world goes away")
	void flushReturnsWhatWasSeen() {
		feed("~~  Residence Info  ~~", "Residence: FierendenMDS-2");

		assertEquals("FierendenMDS-2", reader.flush().orElseThrow().name());
		assertTrue(reader.flush().isEmpty(), "flushing twice must not repeat it");
	}
}
