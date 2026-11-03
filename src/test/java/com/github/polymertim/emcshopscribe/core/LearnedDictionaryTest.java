package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The two dictionaries and the rules between them: what this player learned, and what the
 * mod shipped with. Persistence itself is covered in {@link NameResolverTest}; this is about which of
 * the two answers, and what ends up in the player's file.
 */
class LearnedDictionaryTest {

	@Test
	@DisplayName("names checked by hand ship beside the proved ones and never share a sign text with them (D-52)")
	void reviewedNames(@TempDir Path dir) throws IOException {
		java.util.Map<String, String> reviewed = new java.util.HashMap<>();
		java.util.Map<String, String> proved = new java.util.HashMap<>();
		LearnedDictionary.readResource(SeedDictionary.REVIEWED_RESOURCE, reviewed);
		LearnedDictionary.readResource(SeedDictionary.RESOURCE, proved);
		LearnedDictionary fresh = LearnedDictionary.load(dir.resolve("learned-names.properties"));

		assertFalse(reviewed.isEmpty());
		assertTrue(java.util.Collections.disjoint(reviewed.keySet(), proved.keySet()), "shared: " + reviewed.keySet());
		assertEquals(reviewed.size() + proved.size(), fresh.seedSize());
		assertEquals(java.util.Optional.of("Frog Spawn Egg"), fresh.lookup("Cold"));
		reviewed.keySet().forEach(key -> assertEquals(Catalog.normalize(key), key, "keys are stored normalized"));
	}

	@Test
	@DisplayName("the shipped seed answers when the player has learned nothing")
	void seedAnswersOnAFreshInstall(@TempDir Path dir) throws IOException {
		LearnedDictionary fresh = LearnedDictionary.load(dir.resolve("learned-names.properties"));

		assertEquals(0, fresh.size(), "nothing learned yet");
		assertTrue(fresh.seedSize() > 100, "but the mod ships a dictionary");
		assertEquals("Lime Stained Glass", fresh.lookup("Lime Glass").orElse(null));
	}

	@Test
	@DisplayName("the player's own confirmation beats the shipped seed")
	void thePlayersOwnKnowledgeWins(@TempDir Path dir) throws IOException {
		Path file = dir.resolve("learned-names.properties");
		Files.writeString(file, "lime\\ glass=Something They Confirmed\n", StandardCharsets.UTF_8);

		LearnedDictionary dictionary = LearnedDictionary.load(file);

		// They confirmed it against the container in front of them, on their own residence. The seed
		// is one shop owner's walk; this is theirs.
		assertEquals("Something They Confirmed", dictionary.lookup("Lime Glass").orElse(null));
	}

	@Test
	@DisplayName("re-learning what the seed already says does not grow the player's file")
	void teachingWhatTheSeedKnowsIsANoOp(@TempDir Path dir) throws IOException {
		LearnedDictionary dictionary = LearnedDictionary.load(dir.resolve("learned-names.properties"));

		dictionary.teach("Lime Glass", "Lime Stained Glass");
		assertEquals(0, dictionary.size(), "the seed already said exactly this");

		dictionary.teach("Lime Glass", "Lime Terracotta");
		assertEquals(1, dictionary.size(), "but a DIFFERENT answer is theirs to keep");
	}

	@Test
	@DisplayName("a fresh confirmation overrules the player's own stale entry")
	void aConfirmationBeatsTheirOwnOldMistake(@TempDir Path dir) throws IOException {
		Path file = dir.resolve("learned-names.properties");
		// The shape a poisoned pair leaves behind: their file says one thing, the seed and the barrel
		// in front of them say another. Before 4.10 the seed-skip fired first and this entry survived
		// its own correction — for good, since lookup prefers their file.
		Files.writeString(file, "lime\\ glass=Lime Terracotta\n", StandardCharsets.UTF_8);
		LearnedDictionary dictionary = LearnedDictionary.load(file);

		dictionary.teach("Lime Glass", "Lime Stained Glass");

		assertEquals("Lime Stained Glass", dictionary.lookup("Lime Glass").orElse(null),
				"the container was open when this was confirmed; the stale entry was not");
		assertTrue(dictionary.hasUnsavedChanges(), "a correction the file has not got yet must be saved");

		dictionary.save(file);

		assertEquals("Lime Stained Glass", LearnedDictionary.load(file).lookup("Lime Glass").orElse(null),
				"the correction has to survive the next launch, or it was never really made");
		assertEquals(0, LearnedDictionary.load(file).size(),
				"and it is dropped rather than duplicated, so a later seed is not shadowed by a copy");
	}

	@Test
	@DisplayName("a correction is a change worth saving, though it adds nothing")
	void correctionsCountAsChanges(@TempDir Path dir) throws IOException {
		Path file = dir.resolve("learned-names.properties");
		LearnedDictionary dictionary = LearnedDictionary.load(file);
		dictionary.teach("Made Up Sign", "Stone");
		dictionary.save(file);

		assertFalse(dictionary.hasUnsavedChanges(), "just written out");

		dictionary.teach("Made Up Sign", "Andesite");

		// The capture path saves on exactly this signal. It used to save when the dictionary GREW,
		// which a correction never does — so the fix stayed in memory and the file kept the old answer.
		assertEquals(1, dictionary.size(), "a correction replaces a name, it does not add one");
		assertTrue(dictionary.hasUnsavedChanges(), "the file still says Stone");

		dictionary.save(file);

		assertFalse(dictionary.hasUnsavedChanges());
		assertEquals("Andesite", LearnedDictionary.load(file).lookup("Made Up Sign").orElse(null));

		dictionary.teach("Made Up Sign", "Andesite");

		assertFalse(dictionary.hasUnsavedChanges(), "re-confirming what it already says is not a change");
	}

	@Test
	@DisplayName("saving writes only what the player learned, never the seed")
	void savingDoesNotBakeInTheSeed(@TempDir Path dir) throws IOException {
		Path file = dir.resolve("learned-names.properties");
		LearnedDictionary dictionary = LearnedDictionary.load(file);
		dictionary.teach("Made Up Sign", "Stone");
		dictionary.save(file);

		String written = Files.readString(file, StandardCharsets.UTF_8);

		assertTrue(written.contains("Stone"), written);
		// Baking the seed into every user's file would freeze it: a later, better seed could never
		// reach anyone who had already run the mod once.
		assertTrue(written.lines().filter(line -> !line.startsWith("#")).filter(line -> !line.isBlank()).count() == 1,
				"only the player's own line should be in their file:\n" + written);
	}
}
