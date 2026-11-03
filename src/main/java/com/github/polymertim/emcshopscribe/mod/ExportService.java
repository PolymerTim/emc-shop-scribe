package com.github.polymertim.emcshopscribe.mod;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.github.polymertim.emcshopscribe.core.CaptureLog;
import com.github.polymertim.emcshopscribe.core.CaptureRecord;
import com.github.polymertim.emcshopscribe.core.Config;
import com.github.polymertim.emcshopscribe.core.ExportScope;
import com.github.polymertim.emcshopscribe.core.FullCsv;
import com.github.polymertim.emcshopscribe.core.ItemNames;
import com.github.polymertim.emcshopscribe.core.ScanCsv;
import com.github.polymertim.emcshopscribe.core.ShopExport;
import com.github.polymertim.emcshopscribe.core.ShopkeeperCsv;
import com.github.polymertim.emcshopscribe.core.UnresolvedReport;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@code /scribe export}: the capture log turned into the three files the owner actually uses
 * (docs/specs/capture-and-export.md §6). The decisions all live in {@code …core}
 * ({@link ShopExport}, {@link ShopkeeperCsv}, {@link FullCsv}, {@link UnresolvedReport}); this class
 * only supplies what a running client knows — where the files go, who is logged in, and the catalog
 * the stock count needs to match names through.
 *
 * <p><b>The same three names every time</b>, overwritten in place rather than stamped with the date:
 * re-importing into Shopkeeper means picking a file in a dialog, and a folder that fills up with
 * near-identical names is a folder where the wrong one gets picked. The history is not at risk —
 * the log is the source of truth (D-08) and these are derived views of it, regenerated in a second.
 *
 * <p>Export is deliberately <b>not</b> gated on recording being on: it reads what has already been
 * captured and writes where the log already is. It is also the one command that writes files without
 * the player having recorded anything this session, which is why it says nothing was captured
 * instead of leaving three empty files behind.
 */
public final class ExportService {

	private static final Logger LOGGER = LoggerFactory.getLogger(EmcShopScribeClient.MOD_ID);

	/** The importable one: EMC Shopkeeper's inventory CSV (§6.2). */
	public static final String INVENTORY_FILE = "shopkeeper-inventory.csv";

	/** The analyst's one: every record, flattened (§6.1). */
	public static final String FULL_FILE = "all-captures.csv";

	/** The errand list: shops that could not be identified, and how to fix each. */
	public static final String UNRESOLVED_FILE = "unresolved.txt";

	/** What area scans found: signs only, no stock, possibly other players' shops (D-47). */
	public static final String SCAN_FILE = "scanned-signs.csv";

	private ExportService() {
	}

	public static Path scanFile(Minecraft client) {
		return directory(client).resolve(SCAN_FILE);
	}

	public static Path inventoryFile(Minecraft client) {
		return directory(client).resolve(INVENTORY_FILE);
	}

	public static Path fullFile(Minecraft client) {
		return directory(client).resolve(FULL_FILE);
	}

	public static Path unresolvedFile(Minecraft client) {
		return directory(client).resolve(UNRESOLVED_FILE);
	}

	/**
	 * Reads the whole capture history, writes the three files and {@return what to tell the player}.
	 *
	 * <p>Returned as text rather than sent to chat directly for the same reason
	 * {@code ScribeCommand.statusLines} is: the dev capture probe drives a real client and has no
	 * eyes, and an export nobody reads is an export nobody checks.
	 */
	public static List<String> export(Minecraft client) {
		return export(client, null);
	}

	/**
	 * {@return the same, over an explicitly asked-for range}
	 *
	 * @param scope null for the default — this client session, falling back to the most recent lap
	 *              (D-32). {@code /scribe export all} and {@code /scribe export days N} pass one.
	 */
	public static List<String> export(Minecraft client, ExportScope.Scope scope) {
		List<String> lines = new ArrayList<>();
		CaptureLog.ReadResult history;

		try {
			history = new CaptureLog(CaptureService.logFile(client)).readAll();
		} catch (IOException e) {
			LOGGER.error("Could not read the capture log", e);
			return List.of("Could not read " + CaptureService.logFile(client) + " — see the game log.");
		}

		if (history.records().isEmpty()) {
			return List.of("Nothing has been captured yet, so there is nothing to export."
					+ " Run /scribe on and open your shop containers.");
		}

		Instant now = Instant.now();
		Config config = ConfigService.get(client);
		String login = client.player == null ? null : client.player.getGameProfile().name();
		// Each file finds its own range from its own kind of record. A scan must not count as "captured
		// this session" for the inventory, or scanning today would empty a file about last week's walk.
		List<CaptureRecord> opened = ofMode(history.records(), CaptureRecord.Mode.CONTAINER);
		List<CaptureRecord> scans = ofMode(history.records(), CaptureRecord.Mode.SCAN);
		ExportScope.Scope covered = scope != null ? scope : ExportScope.session(opened, RecordingState.sessionStart());
		ExportScope.Scope scansCovered = scope != null ? scope : ExportScope.session(scans, RecordingState.sessionStart());
		List<CaptureRecord> scanned = ScanCsv.select(scans, scansCovered.since());
		ShopExport.Result result = ShopExport.build(opened,
				ShopExport.Options.of(config, login, covered, now), ResolverService.canonicalNames(client));

		try {
			Path directory = directory(client);
			Files.createDirectories(directory);
			Files.writeString(inventoryFile(client), ShopkeeperCsv.render(result), StandardCharsets.UTF_8);
			ItemNames names = ResolverService.itemNames(client);
			Files.writeString(fullFile(client), FullCsv.render(history.records(), names), StandardCharsets.UTF_8);
			Files.writeString(unresolvedFile(client), UnresolvedReport.render(result, now), StandardCharsets.UTF_8);

			if (!scans.isEmpty()) {
				Files.writeString(scanFile(client), ScanCsv.render(scanned, names), StandardCharsets.UTF_8);
			}
		} catch (IOException e) {
			LOGGER.error("Could not write the export files to {}", directory(client), e);
			return List.of("Could not write the export files to " + directory(client) + " — see the game log.");
		}

		ShopExport.Summary summary = result.summary();

		if (!opened.isEmpty()) {
			lines.add("Exported " + summary.rows() + " item" + (summary.rows() == 1 ? "" : "s")
					+ " from " + summary.shops() + " shop sign" + (summary.shops() == 1 ? "" : "s")
					+ " to " + INVENTORY_FILE + " — import that into EMC Shopkeeper.");

			// Which stocktaking session this file describes, in the same breath as the numbers — the
			// file is a point-in-time inventory (D-32), and a reader who does not know which point in
			// time has a list of numbers rather than an inventory.
			lines.add(coveredLine(covered, summary));
		}

		if (!scans.isEmpty()) {
			lines.add("Wrote " + scanned.size() + " scanned shop sign" + (scanned.size() == 1 ? "" : "s")
					+ " to " + SCAN_FILE + " (signs only, no stock), covering " + scansCovered.what() + ".");
		}

		lines.add("Files are in " + directory(client) + " (" + FULL_FILE + " holds all "
				+ history.records().size() + " captures).");

		// The item names in the file are only as good as the catalog behind them: with EMC
		// Shopkeeper's items.xml the mod writes that program's own spellings and every row matches,
		// without it the names are Minecraft's and some will not be recognised on import.
		if (ResolverService.catalogSize() == 0) {
			lines.add("No item catalog is loaded, so the item names are Minecraft's own and Shopkeeper"
					+ " may not recognise them all — set " + Config.KEY_CATALOG_PATH + " in the settings"
					+ " to EMC Shopkeeper's items.xml.");
		}

		if (summary.unresolved() > 0) {
			lines.add(summary.unresolved() + " shop sign" + (summary.unresolved() == 1 ? "" : "s")
					+ " could not be identified and " + (summary.unresolved() == 1 ? "was" : "were")
					+ " left out — " + UNRESOLVED_FILE + " says how to fix that.");
		}

		if (summary.foreign() > 0) {
			lines.add(summary.foreign() + " shop sign" + (summary.foreign() == 1 ? "" : "s")
					+ " belonging to another account " + (summary.foreign() == 1 ? "was" : "were")
					+ " left out (" + Config.KEY_MY_ACCOUNTS + " in the settings).");
		}

		for (String warning : summary.warnings()) {
			lines.add("Note: " + warning);
		}

		if (!history.unreadableLines().isEmpty()) {
			lines.add(history.unreadableLines().size() + " line(s) of the log could not be read and were skipped.");
		}

		LOGGER.info("Exported {} rows from {} shops to {}", summary.rows(), summary.shops(), inventoryFile(client));
		return List.copyOf(lines);
	}

	/**
	 * {@return the line that says which stocktaking session the file describes}
	 *
	 * <p>It always says what was covered and, when anything was left out, how to get the rest — the
	 * old wording ("N captures older than 30 days were left out") named a setting the owner then had
	 * to go and edit, which is a worse answer than a command they can type now. The <b>lap</b> case
	 * says outright that it is a fallback: that scope is a guess at where one walk ends and the next
	 * begins, and a guess the reader knows about is a guess they can check.
	 */
	private static String coveredLine(ExportScope.Scope scope, ShopExport.Summary summary) {
		String covered = scope.kind() == ExportScope.Kind.LAP
				? "Nothing was captured since this game started, so the file covers " + scope.what() + "."
				: "The file covers " + scope.what() + ".";

		if (summary.outOfScope() == 0) {
			return covered;
		}

		return covered + " " + summary.outOfScope() + " earlier capture"
				+ (summary.outOfScope() == 1 ? " is" : "s are") + " in the log but not in this file"
				+ " — /scribe export all covers everything, /scribe export days N a window.";
	}

	private static List<CaptureRecord> ofMode(List<CaptureRecord> records, CaptureRecord.Mode mode) {
		return records.stream().filter(record -> record.mode() == mode).toList();
	}

	private static Path directory(Minecraft client) {
		return CaptureService.logFile(client).getParent();
	}
}
