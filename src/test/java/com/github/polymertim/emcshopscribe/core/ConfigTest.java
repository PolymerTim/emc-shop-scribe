package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * The config half (docs/specs/capture-and-export.md §7): the defaults a fresh install runs
 * with, a file the owner can edit without breaking the mod, and Mode 2 staying off however the file
 * is written (D-03).
 */
class ConfigTest {

	private final List<String> problems = new ArrayList<>();

	private Config parse(String text) {
		return Config.parse(text, problems::add);
	}

	@Nested
	@DisplayName("Defaults and the round trip")
	class Defaults {

		@Test
		@DisplayName("an absent config file is the same as an empty one: the documented defaults")
		void emptyFileGivesDefaults() {
			assertEquals(Config.defaults(), parse(""));
			assertEquals(List.of(), Config.defaults().myAccounts());
			assertEquals("", Config.defaults().catalogPath());
			assertEquals(30, Config.defaults().exportStalenessDays());
			assertTrue(Config.defaults().exportIncludeInferred());
			assertTrue(Config.defaults().captureOnlyMyShops(), "somebody else's shop is not recorded (D-36)");
		}

		@Test
		@DisplayName("what the mod writes reads back as what it wrote")
		void renderRoundTrips() {
			Config config = new Config(List.of("AltAccount", "AltAccount2"),
					"C:\\Users\\Steve\\AppData\\Roaming\\EMC Shopkeeper\\items.xml",
					false, true, false, false, 48, false, 7);

			assertEquals(config, parse(config.render()));
			assertEquals(List.of(), problems, "the mod's own output must parse cleanly");
		}

		@Test
		@DisplayName("a Windows path survives the round trip with its backslashes")
		void windowsPathSurvives() {
			String path = "C:\\Users\\Steve\\Documents\\emc-shopkeeper-update\\items.xml";
			Config config = parse(Config.KEY_CATALOG_PATH + " = " + path);

			assertEquals(path, config.catalogPath());
		}
	}

	@Nested
	@DisplayName("Reading a file the owner edited")
	class Editing {

		@Test
		@DisplayName("accounts are comma-separated, trimmed, and blanks dropped")
		void accountList() {
			Config config = parse("myAccounts = AltAccount ,  AltAccount2 , ,");

			assertEquals(List.of("AltAccount", "AltAccount2"), config.myAccounts());
		}

		@Test
		@DisplayName("the logged-in account is always one of `my accounts`, whatever the file says")
		void loginIsAlwaysMine() {
			Set<String> accounts = parse("myAccounts = AltAccount").accountsFor("FierendenMDS");

			assertEquals(Set.of("fierendenmds", "altaccount"), accounts);
		}

		@Test
		@DisplayName("comments, blank lines and unknown keys are ignored")
		void ignoresNoise() {
			Config config = parse("""
					# a note from the owner
					!and another

					export.stalenessDays = 90
					somethingFromANewerVersion = 12
					""");

			assertEquals(90, config.exportStalenessDays());
			assertEquals(List.of(), problems, "an unknown key is a newer version's, not a mistake");
		}

		@Test
		@DisplayName("a mistyped value falls back to the default and says so, rather than stopping the mod")
		void badValuesFallBack() {
			Config config = parse("""
					export.stalenessDays = thirty
					export.includeInferred = yes
					mode2.range = -5
					this line has no equals sign
					""");

			assertEquals(30, config.exportStalenessDays());
			assertTrue(config.exportIncludeInferred());
			assertEquals(32, config.mode2Range());
			assertEquals(4, problems.size(), problems.toString());
		}

		@Test
		@DisplayName("keys are matched case-insensitively — the owner is not a compiler")
		void keysAreCaseInsensitive() {
			assertEquals(List.of("AltAccount2"), parse("MyAccounts = AltAccount2").myAccounts());
		}
	}

	@Nested
	@DisplayName("Mode 2 is hard-disabled, not merely defaulted off (D-03)")
	class ModeTwo {

		@Test
		@DisplayName("the key is present and readable, so the file shows what the mod could do")
		void keyIsPresent() {
			assertTrue(Config.defaults().render().contains(Config.KEY_MODE2_ENABLED));
			assertTrue(parse("mode2.enabled = true").mode2Requested());
		}

		@Test
		@DisplayName("but setting it true does not enable Mode 2 until staff approve it")
		void requestingItChangesNothing() {
			assertFalse(Config.MODE_2_AVAILABLE, "flip this only with the staff answer in hand");
			assertFalse(parse("mode2.enabled = true").mode2Enabled());
		}

		@Test
		@DisplayName("its restriction settings are kept, ready for whatever conditions staff set")
		void restrictionsAreKept() {
			Config config = parse("""
					mode2.lineOfSight = false
					mode2.ownResOnly = false
					mode2.range = 64
					""");

			assertFalse(config.mode2LineOfSight());
			assertFalse(config.mode2OwnResOnly());
			assertEquals(64, config.mode2Range());
		}
	}
}
