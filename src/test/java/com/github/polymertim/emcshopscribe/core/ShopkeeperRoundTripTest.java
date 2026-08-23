package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.abort;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The round trip, end to end and unattended: this mod's export → <b>EMC Shopkeeper's own importer</b>
 * → the inventory it stored, read back and compared.
 *
 * <p>This is the only test on either side that reaches past the *shape* of the file.
 * {@link ShopkeeperContractTest} checks that our columns are the ones their reader matches on and
 * that our prices fit their pattern; what it cannot see is what happens after the import — whether
 * their item catalog <b>recognises the names we write</b> (the trap: their canonical name for oak
 * planks is "Oak Plank", singular), whether our counted quantities survive as those numbers, and
 * whether a lot size and a price come back out paired the way an EMC sign states them.
 *
 * <p>It runs their CLI (their task 3.13, `docs/specs/inventory-cli.md` over there) against a
 * throwaway profile in a temp directory — <b>never</b> the owner's real one — and follows that
 * spec's three notes for callers: the fat jar rather than the installed launcher, {@code --out}
 * rather than shell redirection (Windows PowerShell re-encodes redirected stdout to UTF-16), and
 * always an explicit {@code --profile-dir}. Their exit code is the verdict, never their stderr:
 * problem rows and fatal errors deliberately share that stream, and a known cosmetic shutdown race
 * over there can print to it on a run that succeeded.
 *
 * <p><b>Skips</b> when their checkout, their built jar, or a JVM new enough to run it is missing —
 * the two projects coordinate, they do not couple, and neither may become unbuildable without the
 * other. Overrides: {@code -Demcscribe.shopkeeperJar=<path>}, {@code -Demcscribe.shopkeeperJava=<path>}.
 */
class ShopkeeperRoundTripTest {

	/** Their fat jar: the installed app's launcher is GUI-only and has no console (their §8). */
	private static final String JAR_GLOB = "emc-shopkeeper-*-jar-with-dependencies.jar";

	private static final Instant CAPTURED_AT = Instant.parse("2026-07-27T12:00:00Z");

	@Test
	@DisplayName("what this mod exports is what EMC Shopkeeper stores — names, quantities, lots, prices")
	void roundTrip(@TempDir Path work) throws Exception {
		Path jar = shopkeeperJar();
		assumeTrue(jar != null, "EMC Shopkeeper's fat jar was not found — skipping the round trip"
				+ " (build it with `mvn package` in the sibling checkout, or set -Demcscribe.shopkeeperJar)");

		// The shops: one ordinary, one whose catalog name differs from Minecraft's, one FREE, and one
		// that only buys. The last two are the rows most easily got wrong in either direction.
		List<CaptureRecord> captures = List.of(
				shop("Dpslt Lapis Ore", "Deepslate Lapis Lazuli Ore", 1, Price.of(10_000), Price.of(1_000), 17, 0),
				shop("Oak Planks", "Oak Plank", 64, Price.of(16), null, 30, 1),
				shop("Stone", "Stone", 64, Price.FREE_PRICE, null, 20, 2),
				shop("Cobblestone", "Cobblestone", 16, null, Price.of(4), 12, 3));

		ShopExport.Result exported = ShopExport.build(captures,
				new ShopExport.Options(Set.of("FierendenMDS"), true, ExportScope.everything(), CAPTURED_AT), null);
		assertEquals(4, exported.rows().size(), "the fixture should export four rows");

		Path csv = work.resolve("shopkeeper-inventory.csv");
		Path dump = work.resolve("dump.csv");
		Files.writeString(csv, ShopkeeperCsv.render(exported), StandardCharsets.UTF_8);

		Run run = run(jar, work.resolve("profile"), csv, dump);

		// 0 = every row applied; 2 = applied but some row was a problem — an item name they did not
		// recognise lands here, which is precisely the failure this test exists to catch.
		assertEquals(0, run.exitCode(), "EMC Shopkeeper rejected rows we wrote.\nstdout: " + run.out()
				+ "\nstderr: " + run.err() + "\nfile:\n" + Files.readString(csv, StandardCharsets.UTF_8));
		assertTrue(run.out().contains("4 add"), "expected four added rows, got: " + run.out());

		Map<String, List<String>> stored = readDump(dump);
		assertEquals(4, stored.size(), "expected four items in the inventory, got " + stored.keySet());

		assertRow(stored, "Deepslate Lapis Lazuli Ore", "17", "1", "10000");
		// The name we wrote is their catalog's spelling, so it stays put rather than being flagged.
		assertRow(stored, "Oak Plank", "30", "64", "16");
		// B FREE exports as 0, never as blank: blank means "keep the old price" in their importer.
		assertRow(stored, "Stone", "20", "64", "0");
		// A sell-only sign states no asking price, and inventing one would put a fiction in their
		// price list — so both price columns stay empty on their side too.
		assertRow(stored, "Cobblestone", "12", "", "");

		// The one expected difference, documented on both sides: we leave Low Threshold blank, which
		// their importer reads as "keep existing" — on a fresh profile that settles at 0.
		assertEquals("0", stored.get("Stone").get(1), "Low Threshold should settle at 0 on a fresh profile");
	}

	// ---------------------------------------------------------------- running their CLI

	private record Run(int exitCode, String out, String err) {
	}

	private static Run run(Path jar, Path profileDir, Path csv, Path dump) throws IOException, InterruptedException {
		List<String> command = List.of(java(), "-jar", jar.toString(),
				"--profile-dir=" + profileDir, "--profile=scribe-round-trip",
				"--import-inventory=" + csv,
				"--inventory", "--format=CSV", "--out=" + dump);

		Process process = new ProcessBuilder(command).start();
		String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		String err = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

		assumeTrue(process.waitFor(3, TimeUnit.MINUTES), "EMC Shopkeeper's CLI did not finish in three minutes");

		// A JVM too old to load their classes is a machine fact, not a failure of this project.
		if (err.contains("UnsupportedClassVersionError")) {
			abort("this machine's `java` cannot run EMC Shopkeeper's jar (" + err.strip()
					+ ") — set -Demcscribe.shopkeeperJava to a newer JVM");
		}

		return new Run(process.exitValue(), out, err);
	}

	private static String java() {
		String override = System.getProperty("emcscribe.shopkeeperJava");
		return override == null || override.isBlank() ? "java" : override;
	}

	private static Path shopkeeperJar() throws IOException {
		String override = System.getProperty("emcscribe.shopkeeperJar");

		if (override != null && !override.isBlank()) {
			Path path = Path.of(override);
			return Files.isReadable(path) ? path : null;
		}

		Path target = Path.of("..", "emc-shopkeeper-update", "target");

		if (!Files.isDirectory(target)) {
			return null;
		}

		try (var jars = Files.newDirectoryStream(target, JAR_GLOB)) {
			for (Path jar : jars) {
				return jar;
			}
		}

		return null;
	}

	// ---------------------------------------------------------------- reading their dump

	/** {@return their inventory CSV as item name → the row's remaining cells} */
	private static Map<String, List<String>> readDump(Path dump) throws IOException {
		assertTrue(Files.exists(dump), "EMC Shopkeeper wrote no inventory dump at " + dump);

		List<String> lines = Files.readAllLines(dump, StandardCharsets.UTF_8);
		assertTrue(lines.size() > 1, "the inventory dump has no rows: " + lines);

		List<String> header = ShopkeeperCsvTest.cells(lines.get(0));
		assertEquals(List.of("Item", "Quantity", "Low Threshold", "Lot Size", "Price per Lot"),
				header.subList(0, 5), "their dump's columns moved");

		Map<String, List<String>> rows = new HashMap<>();

		for (String line : lines.subList(1, lines.size())) {
			if (!line.isBlank()) {
				List<String> cells = ShopkeeperCsvTest.cells(line);
				rows.put(cells.get(0), cells.subList(1, cells.size()));
			}
		}

		return rows;
	}

	private static void assertRow(Map<String, List<String>> stored, String item, String quantity, String lotSize,
			String price) {
		List<String> cells = stored.get(item);
		assertTrue(cells != null, "EMC Shopkeeper did not store an item called '" + item + "' — it holds "
				+ stored.keySet());

		assertEquals(quantity, cells.get(0), item + " quantity");
		assertEquals(lotSize, cells.get(2), item + " lot size");
		assertEquals(price, cells.get(3), item + " price per lot");
	}

	// ---------------------------------------------------------------- the captured shops

	/** One captured shop, the shape {@code ContainerCapture} produces (see `ShopExportTest`). */
	private static CaptureRecord shop(String signText, String resolved, int lotQty, Price buy, Price sell,
			int count, int index) {
		Position sign = new Position(index, -60, 1);
		Position container = new Position(index, -60, 0);

		CaptureRecord.ContainerSnapshot snapshot = new CaptureRecord.ContainerSnapshot(container,
				"minecraft:barrel", false,
				List.of(new CaptureRecord.ItemStack("minecraft:" + resolved.toLowerCase().replace(' ', '_'),
						resolved, count)),
				27, false, false, false);

		List<String> lines = new ArrayList<>(List.of("FierendenMDS", Integer.toString(lotQty), "B", signText));

		return new CaptureRecord(CAPTURED_AT, CaptureRecord.Mode.CONTAINER, "FierendenMDS", "minecraft:overworld",
				"smp5", null,
				new CaptureRecord.SignSnapshot(sign, "minecraft:oak_wall_sign", "south", lines, null,
						List.of("", "", "", "")),
				new ParsedSign(ParsedSign.Kind.SHOP, "FierendenMDS", lotQty, buy, sell, signText, List.of()),
				Resolution.confirmed(resolved), snapshot, false, null);
	}
}
