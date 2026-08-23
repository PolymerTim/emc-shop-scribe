package com.github.polymertim.emcshopscribe.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

/**
 * Regenerates the mod's built-in dictionary from a real capture log:
 *
 * <pre>gradlew seedDictionary -Plog=&lt;path to captures.jsonl&gt;</pre>
 *
 * <p>It exists so the shipped file is <b>reproducible rather than hand-made</b>. A dictionary
 * somebody typed out once cannot be checked, cannot be rebuilt after a better walk, and quietly
 * becomes the only copy of knowledge nobody can re-derive. This turns "which log, run through what"
 * into a command, and records the answer in the file's own header.
 *
 * <p>It reads a log and writes a resource; it never touches the game, and the rule it applies lives
 * in {@link SeedDictionary} under unit test. Deliberately <b>not</b> wired into {@code build} — the
 * seed changes when someone walks a shop, not when someone compiles.
 */
public final class SeedDictionaryTool {

	private SeedDictionaryTool() {
	}

	public static void main(String[] args) throws IOException {
		if (args.length < 2) {
			System.err.println("usage: SeedDictionaryTool <captures.jsonl> <output.properties> [--since <ISO instant>]");
			System.exit(2);
			return;
		}

		Path log = Path.of(args[0]);
		Path out = Path.of(args[1]);
		String since = args.length >= 4 && "--since".equals(args[2]) ? args[3] : null;

		CaptureLog.ReadResult read = new CaptureLog(log).readAll();
		List<CaptureRecord> records = read.records().stream()
				.filter(record -> since == null || record.ts() == null
						|| !record.ts().isBefore(java.time.Instant.parse(since)))
				.toList();

		SeedDictionary.Result result = SeedDictionary.build(records);

		System.out.println("read " + read.records().size() + " records from " + log
				+ (since == null ? "" : " (" + records.size() + " of them since " + since + ")"));
		System.out.println("shop signs seen:        " + result.shops());
		System.out.println("names confirmed:        " + result.entries().size());
		System.out.println("taught nothing:         " + result.withoutConfirmation()
				+ "  (empty container, or contents that do not match the sign)");

		if (!result.conflicts().isEmpty()) {
			System.out.println("DROPPED as contradictory:");
			result.conflicts().forEach(conflict -> System.out.println("  " + conflict));
		}

		if (!read.unreadableLines().isEmpty()) {
			System.out.println("unreadable log lines:   " + read.unreadableLines().size());
		}

		String provenance = "Built " + LocalDate.now() + " from " + result.shops()
				+ " container-confirmed shop signs on a real EMC residence"
				+ (since == null ? "" : ", captured in one stocktaking walk") + ".";

		write(out, SeedDictionary.render(result, provenance));
		System.out.println("wrote " + out);
	}

	private static void write(Path out, String text) {
		try {
			if (out.getParent() != null) {
				Files.createDirectories(out.getParent());
			}

			Files.writeString(out, text, StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
