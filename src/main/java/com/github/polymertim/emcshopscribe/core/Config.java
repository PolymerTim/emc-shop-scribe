package com.github.polymertim.emcshopscribe.core;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * The mod's settings (docs/specs/capture-and-export.md §7), kept out of the game tree so the file
 * format and the defaults can be tested without launching Minecraft. {@code …mod.ConfigService}
 * owns where the file lives and when it is read.
 *
 * <p><b>Deliberately tiny.</b> Every key here earns its place by being something only the player
 * knows (their other accounts, where their catalog lives) or something the staff answer may set
 * (the Mode 2 restrictions). Notably absent: {@code recording} — that is runtime state with no
 * config key at all (D-15), so yesterday's forgotten switch can never still be on today.
 *
 * <p><b>Mode 2 is hard-disabled here, not just defaulted off</b> (D-03): {@link #MODE_2_AVAILABLE}
 * is false until EMC staff approve the area scan, and {@link #mode2Enabled()} reads through it, so
 * a player who sets the key to true still gets a mod that only captures containers they open. The
 * key exists anyway because the answer is expected to arrive as conditions, not as a redesign — and
 * because a file that hides the switch is a file that hides what the mod could do.
 *
 * <p>The file is a plain {@code key = value} text file, parsed by hand rather than by
 * {@link java.util.Properties}: Properties treats a backslash as an escape, which silently mangles
 * the Windows path this mod's one path-shaped setting is going to be given.
 */
public record Config(
		List<String> myAccounts,
		String catalogPath,
		boolean captureOnlyMyShopsRequested,
		boolean mode2Requested,
		boolean mode2LineOfSight,
		boolean mode2OwnResOnly,
		int mode2Range,
		boolean exportIncludeInferred,
		int exportStalenessDays) {

	/** Flipped only when EMC staff approve the area scan (D-03). */
	public static final boolean MODE_2_AVAILABLE = false;

	/**
	 * Whether recording <b>somebody else's</b> shop may be switched on at all (D-36).
	 *
	 * <p>False, and hard-disabled for the same reason Mode 2 is: the permission this mod runs under
	 * describes "when I open one of my own shop containers" (D-28), and on 2026-08-12 a residence
	 * with EMC's <b>preview flag</b> set was found to open a real container screen for a visitor —
	 * so the mod could, and did once, write another player's stock into its log. Until staff say
	 * what they want, the answer is a property of the build rather than a setting anyone could have
	 * left the wrong way.
	 *
	 * <p>The key below exists anyway, and is read through this, exactly as {@code mode2.enabled} is:
	 * the answer is expected as conditions rather than a redesign, and a file that hides the switch
	 * hides what the mod could do.
	 */
	public static final boolean FOREIGN_CAPTURE_AVAILABLE = false;

	public static final String KEY_MY_ACCOUNTS = "myAccounts";
	public static final String KEY_CATALOG_PATH = "catalog.path";
	public static final String KEY_CAPTURE_ONLY_MY_SHOPS = "capture.onlyMyShops";
	public static final String KEY_MODE2_ENABLED = "mode2.enabled";
	public static final String KEY_MODE2_LINE_OF_SIGHT = "mode2.lineOfSight";
	public static final String KEY_MODE2_OWN_RES_ONLY = "mode2.ownResOnly";
	public static final String KEY_MODE2_RANGE = "mode2.range";
	public static final String KEY_EXPORT_INCLUDE_INFERRED = "export.includeInferred";
	public static final String KEY_EXPORT_STALENESS_DAYS = "export.stalenessDays";

	public Config {
		myAccounts = List.copyOf(myAccounts);
		catalogPath = catalogPath == null ? "" : catalogPath.trim();
	}

	/** {@return the settings a fresh install runs with} */
	public static Config defaults() {
		return new Config(List.of(), "", true, false, true, true, 32, true, 30);
	}

	/**
	 * {@return whether Mode 2 may run at all} False until the staff answer is folded in, whatever
	 * the config file says — see {@link #MODE_2_AVAILABLE}.
	 */
	public boolean mode2Enabled() {
		return MODE_2_AVAILABLE && mode2Requested;
	}

	/**
	 * {@return whether a shop sign owned by someone else is skipped rather than recorded}
	 *
	 * <p>Always true until {@link #FOREIGN_CAPTURE_AVAILABLE} is flipped, whatever the config file
	 * says. Note the polarity: the setting can only ever be made <i>stricter</i> by hand, never
	 * looser, which is the safe direction for a switch whose wrong setting would record a stranger's
	 * stock.
	 */
	public boolean captureOnlyMyShops() {
		return !FOREIGN_CAPTURE_AVAILABLE || captureOnlyMyShopsRequested;
	}

	/**
	 * {@return the accounts whose signs count as the player's own}
	 *
	 * <p>The logged-in account is always in the set — you own your own signs — and the configured
	 * list adds the household's other accounts (the res carries flags for them). Matching is
	 * case-insensitive, so the set is lowercased. Since D-36 this set decides whether a capture
	 * happens at all: a shop sign owned by an account outside it is skipped, not recorded — see
	 * {@link Ownership} and {@link #captureOnlyMyShops()}.
	 */
	public Set<String> accountsFor(String login) {
		Set<String> accounts = new LinkedHashSet<>();

		if (login != null && !login.isBlank()) {
			accounts.add(login.trim().toLowerCase(Locale.ROOT));
		}

		for (String account : myAccounts) {
			accounts.add(account.toLowerCase(Locale.ROOT));
		}

		return accounts;
	}

	// ---------------------------------------------------------------- reading

	/**
	 * Reads a config file's text. Unknown keys are ignored and an unreadable value falls back to its
	 * default — a config file the player mistyped must not stop the mod from recording — with each
	 * problem reported to {@code onProblem} so it reaches the log instead of vanishing.
	 */
	public static Config parse(String text, Consumer<String> onProblem) {
		Map<String, String> values = readLines(text, onProblem);
		Config defaults = defaults();

		return new Config(
				accountList(values.get(KEY_MY_ACCOUNTS)),
				values.getOrDefault(KEY_CATALOG_PATH, defaults.catalogPath()),
				bool(values, KEY_CAPTURE_ONLY_MY_SHOPS, defaults.captureOnlyMyShopsRequested(), onProblem),
				bool(values, KEY_MODE2_ENABLED, defaults.mode2Requested(), onProblem),
				bool(values, KEY_MODE2_LINE_OF_SIGHT, defaults.mode2LineOfSight(), onProblem),
				bool(values, KEY_MODE2_OWN_RES_ONLY, defaults.mode2OwnResOnly(), onProblem),
				number(values, KEY_MODE2_RANGE, defaults.mode2Range(), onProblem),
				bool(values, KEY_EXPORT_INCLUDE_INFERRED, defaults.exportIncludeInferred(), onProblem),
				number(values, KEY_EXPORT_STALENESS_DAYS, defaults.exportStalenessDays(), onProblem));
	}

	/** Case-insensitive on keys, literal on values — see the class note on backslashes. */
	private static Map<String, String> readLines(String text, Consumer<String> onProblem) {
		Map<String, String> values = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

		if (text == null) {
			return values;
		}

		for (String raw : text.split("\r?\n")) {
			String line = raw.trim();

			if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) {
				continue;
			}

			int equals = line.indexOf('=');

			if (equals < 1) {
				report(onProblem, "ignored a line that is not `key = value`: " + line);
				continue;
			}

			values.put(line.substring(0, equals).trim(), line.substring(equals + 1).trim());
		}

		return values;
	}

	private static List<String> accountList(String value) {
		List<String> accounts = new ArrayList<>();

		if (value != null) {
			for (String account : value.split(",")) {
				String trimmed = account.trim();

				if (!trimmed.isEmpty()) {
					accounts.add(trimmed);
				}
			}
		}

		return accounts;
	}

	private static boolean bool(Map<String, String> values, String key, boolean fallback, Consumer<String> onProblem) {
		String value = values.get(key);

		if (value == null || value.isEmpty()) {
			return fallback;
		}

		if (value.equalsIgnoreCase("true") || value.equalsIgnoreCase("false")) {
			return Boolean.parseBoolean(value);
		}

		report(onProblem, key + " should be true or false, not `" + value + "` — using " + fallback);
		return fallback;
	}

	private static int number(Map<String, String> values, String key, int fallback, Consumer<String> onProblem) {
		String value = values.get(key);

		if (value == null || value.isEmpty()) {
			return fallback;
		}

		try {
			int parsed = Integer.parseInt(value);

			if (parsed < 0) {
				report(onProblem, key + " cannot be negative — using " + fallback);
				return fallback;
			}

			return parsed;
		} catch (NumberFormatException e) {
			report(onProblem, key + " should be a whole number, not `" + value + "` — using " + fallback);
			return fallback;
		}
	}

	private static void report(Consumer<String> onProblem, String message) {
		if (onProblem != null) {
			onProblem.accept(message);
		}
	}

	// ---------------------------------------------------------------- writing

	/**
	 * {@return this config as the file the player edits}
	 *
	 * <p>Written with its explanations attached: the owner is not a programmer, and a settings file
	 * that says what each line does is the difference between one they can change and one they have
	 * to ask about. Re-reading the output yields an equal config.
	 */
	public String render() {
		StringBuilder out = new StringBuilder();

		out.append("# EMC Shop Scribe settings\n");
		out.append("#\n");
		out.append("# Edit with any text editor and restart Minecraft (or run /scribe reload).\n");
		out.append("# Lines starting with # are notes and are ignored. Values are taken literally,\n");
		out.append("# so a Windows path can be pasted in as-is, backslashes and all.\n");
		out.append("#\n");
		out.append("# Recording is NOT here: it is always off when Minecraft starts, and /scribe on\n");
		out.append("# turns it on for as long as the game is running.\n\n");

		out.append("# Your other Minecraft accounts, separated by commas. Your own login is always\n");
		out.append("# included. This is how the mod knows which shop signs are yours.\n");
		out.append(KEY_MY_ACCOUNTS).append(" = ").append(String.join(", ", myAccounts)).append("\n\n");

		out.append("# Only record shops whose sign carries one of your account names. This is ON and\n");
		out.append("# cannot be switched off in this build. It matters because of one specific case:\n");
		out.append("# a residence can set a flag that lets visitors open every container on it, and\n");
		out.append("# through that the mod would otherwise write down another player's stock. What\n");
		out.append("# EMC staff approved is recording the containers YOU open on YOUR shop, so that\n");
		out.append("# is all this build does. Opening someone else's shop simply records nothing,\n");
		out.append("# and says so.\n");
		out.append(KEY_CAPTURE_ONLY_MY_SHOPS).append(" = ").append(captureOnlyMyShopsRequested).append("\n\n");

		out.append("# Where EMC Shopkeeper's items.xml lives, used to turn EMC's shortened sign names\n");
		out.append("# into full item names. Leave blank to look for items.xml next to this file.\n");
		out.append("# The mod works without it — names are then recorded exactly as the sign shows them.\n");
		out.append(KEY_CATALOG_PATH).append(" = ").append(catalogPath).append("\n\n");

		out.append("# Area scan (Mode 2): reading shop signs around you without opening containers.\n");
		out.append("# It is switched OFF in this build no matter what you put here. EMC staff approved\n");
		out.append("# recording the container you open (2026-08-10); the area scan was not part of that\n");
		out.append("# and has to be asked separately. The settings below are what it would obey.\n");
		out.append(KEY_MODE2_ENABLED).append(" = ").append(mode2Requested).append("\n");
		out.append(KEY_MODE2_LINE_OF_SIGHT).append(" = ").append(mode2LineOfSight).append("\n");
		out.append(KEY_MODE2_OWN_RES_ONLY).append(" = ").append(mode2OwnResOnly).append("\n");
		out.append(KEY_MODE2_RANGE).append(" = ").append(mode2Range).append("\n\n");

		out.append("# Exports. includeInferred keeps rows whose item name the mod worked out rather\n");
		out.append("# than matched exactly.\n");
		out.append("#\n");
		out.append("# /scribe export covers THIS stocktaking session — everything captured since you\n");
		out.append("# started Minecraft — because that is what the file is: a point-in-time inventory\n");
		out.append("# of the containers you just walked. If nothing was captured this session it falls\n");
		out.append("# back to your most recent lap and says so. For more, ask for it: /scribe export all\n");
		out.append("# covers the whole log, /scribe export days N the last N days. stalenessDays below\n");
		out.append("# is only the N that 'days' uses when you do not name one — it no longer drops\n");
		out.append("# anything from an ordinary export.\n");
		out.append(KEY_EXPORT_INCLUDE_INFERRED).append(" = ").append(exportIncludeInferred).append("\n");
		out.append(KEY_EXPORT_STALENESS_DAYS).append(" = ").append(exportStalenessDays).append("\n");

		return out.toString();
	}
}
