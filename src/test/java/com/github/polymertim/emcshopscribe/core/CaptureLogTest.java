package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The capture log (docs/specs/capture-and-export.md §4). The property that matters: what was
 * written re-reads identically, because every export is derived from this file.
 */
class CaptureLogTest {

	@TempDir
	Path dir;

	/** A full Mode 1 record modelled on the 2026-07-19 ground truth (research/sign-ground-truth.md B1). */
	private static CaptureRecord fullRecord() {
		return new CaptureRecord(
				Instant.parse("2026-07-19T22:14:57Z"),
				CaptureRecord.Mode.CONTAINER,
				"FierendenMDS",
				"minecraft:overworld",
				null,
				new CaptureRecord.Residence("FierendenMDS-2", "FierendenMDS", 5496),
				new CaptureRecord.SignSnapshot(
						new Position(120, 64, -37),
						"minecraft:spruce_wall_sign",
						"north",
						List.of("FierendenMDS", "1", "B 1K", "Dpslt Lapis Ore"),
						List.of(
								List.of(new StyledRun("FierendenMDS", null)),
								List.of(new StyledRun("1", null)),
								List.of(new StyledRun("B 1K", "green")),
								List.of(new StyledRun("Dpslt Lapis Ore", null))),
						List.of("", "", "", "")),
				new ParsedSign(ParsedSign.Kind.SHOP, "FierendenMDS", 1, Price.of(1000), null,
						"Dpslt Lapis Ore", List.of("price line had buy-green styling")),
				Resolution.confirmed("Deepslate Lapis Lazuli Ore"),
				new CaptureRecord.ContainerSnapshot(
						new Position(120, 63, -37),
						"minecraft:chest",
						false,
						List.of(new CaptureRecord.ItemStack("minecraft:deepslate_lapis_ore",
								"Deepslate Lapis Lazuli Ore", 17)),
						27, false, true, false),
				false,
				null);
	}

	/** A Mode 2 scan record: no container, no residence, a sell-only FREE price and a scan id. */
	private static CaptureRecord scanRecord() {
		return new CaptureRecord(
				Instant.parse("2026-07-19T22:20:00Z"),
				CaptureRecord.Mode.SCAN,
				"FierendenMDS",
				"minecraft:overworld",
				"smp2",
				null,
				new CaptureRecord.SignSnapshot(
						new Position(-8, 70, 2000),
						"minecraft:oak_sign",
						"south",
						List.of("SomeoneElse", "64", ": 1K S", "Spruce Sign"),
						null,
						List.of("", "", "", "")),
				new ParsedSign(ParsedSign.Kind.SHOP, "SomeoneElse", 64, Price.FREE_PRICE, Price.of(1000),
						"Spruce Sign", List.of()),
				Resolution.exact("Spruce Sign"),
				null,
				true,
				"2026-07-19T22:20:00Z-a3f2");
	}

	@Test
	@DisplayName("a full Mode 1 record re-reads identically")
	void fullRecordRoundTrip() throws IOException {
		CaptureLog log = new CaptureLog(dir.resolve("captures.jsonl"));
		CaptureRecord written = fullRecord();
		log.append(written);

		CaptureLog.ReadResult result = log.read();
		assertEquals(List.of(), result.unreadableLines());
		assertEquals(1, result.size());
		assertEquals(written, result.records().get(0));
	}

	@Test
	@DisplayName("a scan record with nulls, FREE and no styles re-reads identically")
	void scanRecordRoundTrip() throws IOException {
		CaptureLog log = new CaptureLog(dir.resolve("captures.jsonl"));
		CaptureRecord written = scanRecord();
		log.append(written);

		CaptureRecord read = log.read().records().get(0);
		assertEquals(written, read);
		assertNull(read.container());
		assertNull(read.res());
		assertNull(read.sign().frontRuns());
		assertTrue(read.parse().buy().free());
		assertEquals(1000, read.parse().sell().amount());
	}

	@Test
	@DisplayName("records keep their order and the file stays one line per record")
	void appendsInOrder() throws IOException {
		Path file = dir.resolve("captures.jsonl");
		CaptureLog log = new CaptureLog(file);
		log.append(fullRecord());
		log.append(scanRecord());

		assertEquals(2, Files.readAllLines(file, StandardCharsets.UTF_8).size());
		assertEquals(List.of(fullRecord(), scanRecord()), log.read().records());
	}

	@Test
	@DisplayName("the sign snapshot feeds straight back into the parser")
	void snapshotReparses() throws IOException {
		CaptureLog log = new CaptureLog(dir.resolve("captures.jsonl"));
		log.append(fullRecord());

		CaptureRecord read = log.read().records().get(0);
		ParsedSign reparsed = ShopSignParser.parse(read.sign().toSignInput());

		assertEquals(read.parse().kind(), reparsed.kind());
		assertEquals(read.parse().itemText(), reparsed.itemText());
		assertEquals(read.parse().buy().amount(), reparsed.buy().amount());
	}

	@Test
	@DisplayName("the log rotates by size and readAll() still returns the whole history in order")
	void rotation() throws IOException {
		Path file = dir.resolve("captures.jsonl");
		// Room for two records, so six appends rotate a few times.
		long maxBytes = 2 * (CaptureRecordCodec.toJsonLine(fullRecord()).getBytes(StandardCharsets.UTF_8).length + 1);
		CaptureLog log = new CaptureLog(file, maxBytes);

		for (int i = 0; i < 6; i++) {
			log.append(fullRecord());
		}

		assertFalse(log.rotatedFiles().isEmpty(), "the log should have rotated at least once");
		assertTrue(Files.size(file) <= maxBytes, "the current file must stay under the limit");
		assertEquals(6, log.readAll().size());
		assertEquals(6, log.readAll().records().stream().filter(r -> r.equals(fullRecord())).count());
		assertTrue(log.read().size() < 6, "read() sees only the current file");
	}

	@Test
	@DisplayName("a truncated last line costs that line, not the history behind it")
	void survivesATruncatedLine() throws IOException {
		Path file = dir.resolve("captures.jsonl");
		CaptureLog log = new CaptureLog(file);
		log.append(fullRecord());
		Files.writeString(file, "{\"v\":1,\"ts\":\"2026-07-19T22:1",
				StandardCharsets.UTF_8, StandardOpenOption.APPEND);

		CaptureLog.ReadResult result = log.read();
		assertEquals(1, result.size());
		assertEquals(1, result.unreadableLines().size());
	}

	@Test
	@DisplayName("blank lines are skipped silently")
	void blankLines() throws IOException {
		Path file = dir.resolve("captures.jsonl");
		CaptureLog log = new CaptureLog(file);
		log.append(fullRecord());
		Files.writeString(file, "\n\n", StandardCharsets.UTF_8, StandardOpenOption.APPEND);

		assertEquals(1, log.read().size());
		assertEquals(List.of(), log.read().unreadableLines());
	}

	@Test
	@DisplayName("reading a log that doesn't exist yet is empty, not an error")
	void missingFile() throws IOException {
		assertEquals(0, new CaptureLog(dir.resolve("captures.jsonl")).readAll().size());
	}

	@Test
	@DisplayName("fields a newer version added are ignored, so old builds keep reading new logs")
	void unknownFieldsAreIgnored() {
		String line = CaptureRecordCodec.toJsonLine(fullRecord())
				.replaceFirst("\\{", "{\"somethingNew\":{\"nested\":[1,2]},");

		assertEquals(fullRecord(), CaptureRecordCodec.fromJsonLine(line));
	}

	@Test
	@DisplayName("an unknown schema version is refused rather than half-read")
	void unknownSchemaVersion() {
		String line = CaptureRecordCodec.toJsonLine(fullRecord()).replaceFirst("\"v\":1", "\"v\":2");
		IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
				() -> CaptureRecordCodec.fromJsonLine(line));
		assertTrue(e.getMessage().contains("v2"), e.getMessage());
	}

	@Test
	@DisplayName("the learned dictionary survives a restart")
	void dictionarySurvivesRestart() throws IOException {
		Path file = dir.resolve("learned-names.json");
		LearnedDictionary dictionary = new LearnedDictionary();
		dictionary.teach("Dpslt Lapis Ore", "Deepslate Lapis Lazuli Ore");
		dictionary.teach("Lt Blue Gl Tcotta", "Light Blue Glazed Terracotta");
		dictionary.save(file);

		LearnedDictionary reloaded = LearnedDictionary.load(file);
		assertEquals(2, reloaded.size());
		assertEquals("Deepslate Lapis Lazuli Ore", reloaded.lookup("Dpslt Lapis Ore").orElseThrow());
		// Lookup is normalized, so the same sign read with different spacing still hits.
		assertEquals("Light Blue Glazed Terracotta", reloaded.lookup("  Lt Blue  Gl Tcotta").orElseThrow());
	}

	@Test
	@DisplayName("a fresh dictionary file appears where the log lives, and reloading a missing one is empty")
	void dictionaryMissingFile() throws IOException {
		Path file = dir.resolve("learned-names.json");
		assertEquals(0, LearnedDictionary.load(file).size());
		new LearnedDictionary().save(file);
		assertNotNull(LearnedDictionary.load(file));
	}
}
