package com.github.polymertim.emcshopscribe.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Builds the dictionary the mod ships with, out of a real capture log (D-27).
 *
 * <p>EMC abbreviates item names to fit four sign lines — {@code Dpslt Lapis Ore},
 * {@code Lime Gl Tcotta}, {@code Cr Deepslt Tiles} — and the mod's best reader of that shorthand is
 * a container that was open at the time: whatever is inside says what the sign meant. That knowledge
 * is worth keeping rather than re-deriving in every install, so a walk round a large shop is
 * distilled into a file that ships with the mod and gives a fresh install the same vocabulary on its
 * first capture.
 *
 * <p><b>Built with no catalog loaded, and that is the whole point (D-27).</b> The learned dictionary
 * normally stores the <i>catalog's</i> spelling of an item, so a seed built on a machine that has EMC
 * Shopkeeper's {@code items.xml} would carry that project's item names into this repository — the one
 * thing D-06 forbids. Resolving with the catalog switched off maps sign shorthand to <b>Minecraft's
 * own</b> names instead, which this repo is free to ship. Nothing is lost by it: the resolver
 * upgrades a learned name through the catalog whenever one is present ({@code NameResolver#resolve}),
 * so a user with {@code items.xml} still gets that program's spelling in their export.
 *
 * <p>Only <b>container-confirmed</b> pairs are kept. A guess is not knowledge worth shipping to
 * strangers, and a wrong pair in a seed is worse than no seed at all: it resolves confidently, it
 * needs no container to be open, and nobody who installs the mod knows it is there. So an inferred
 * name, an empty container and an ambiguous match all produce nothing.
 *
 * <p><b>The hazard this pass cannot see, and why the diff is reviewed before it is committed.</b>
 * D-29's protection — refusing a container that names a <i>different</i> item from an exact sign
 * name — needs a catalog to know that the sign text is a real item name, and this pass deliberately
 * runs without one. So a <b>cross-stocked</b> container during a seeding walk (the Honey Block barrel
 * holding Honeycomb Blocks, which really happened here) would confirm and teach the wrong pair, and
 * nothing in the output would look unusual. The safeguards are that the walk is deliberate, the shop
 * belongs to someone who knows what they stock, and the generated file is read as a diff before it is
 * committed — not that the pass is clever enough to catch it.
 */
public final class SeedDictionary {

	/** The bundled file's location on the classpath, read by {@link LearnedDictionary}. */
	public static final String RESOURCE = "/emcshopscribe/seed-names.properties";

	/**
	 * Names the owner checked by hand, which no container could prove (D-52): signs EMC renders the same
	 * for several items, and variants. Edited by hand, never written by this class.
	 */
	public static final String REVIEWED_RESOURCE = "/emcshopscribe/reviewed-names.properties";

	/**
	 * @param entries              normalized sign text → Minecraft item name, sorted for a readable diff
	 * @param conflicts            sign texts that confirmed as two different items — kept out of the
	 *                             file entirely, because a dictionary that contradicts itself is worse
	 *                             than one that stays quiet
	 * @param shops                shop signs the pass looked at
	 * @param withoutConfirmation  shops that taught nothing: an empty container, or contents that did
	 *                             not match the sign
	 */
	public record Result(Map<String, String> entries, List<String> conflicts, int shops,
			int withoutConfirmation) {

		public Result {
			entries = Map.copyOf(entries);
			conflicts = List.copyOf(conflicts);
		}
	}

	private SeedDictionary() {
	}

	/**
	 * {@return what a seeding pass over these captures learned}
	 *
	 * <p>Every record is resolved <b>independently</b>, through the shipped resolver with no catalog
	 * and no dictionary behind it. Independence matters: sharing one dictionary across the pass would
	 * let an early record change how a later one resolves, and the file would then depend on the order
	 * the log happens to be in.
	 */
	public static Result build(List<CaptureRecord> records) {
		NameResolver resolver = new NameResolver(null, null);
		Map<String, String> entries = new TreeMap<>();
		// Every item a sign text confirmed as, in the order first seen — one bucket per key, so a text
		// that flip-flops (A, then B, then A again) is named once in the printout rather than once per
		// change of mind.
		Map<String, Set<String>> confirmedAs = new LinkedHashMap<>();
		int shops = 0;
		int withoutConfirmation = 0;

		for (CaptureRecord record : records) {
			if (record == null || record.mode() != CaptureRecord.Mode.CONTAINER || record.parse() == null
					|| record.parse().kind() != ParsedSign.Kind.SHOP || record.container() == null) {
				continue;
			}

			shops++;
			String signText = record.parse().itemText();
			Resolution resolution = resolver.resolveWithContainerItems(signText, itemsOf(record));

			if (resolution.status() != Resolution.Status.CONFIRMED || resolution.item() == null) {
				withoutConfirmation++;
				continue;
			}

			String key = Catalog.normalize(signText);
			entries.put(key, resolution.item());
			confirmedAs.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(resolution.item());
		}

		List<String> conflicts = new ArrayList<>();

		for (Map.Entry<String, Set<String>> confirmed : confirmedAs.entrySet()) {
			if (confirmed.getValue().size() > 1) {
				conflicts.add(confirmed.getKey() + " (" + String.join(" / ", confirmed.getValue()) + ")");
				entries.remove(confirmed.getKey());
			}
		}

		return new Result(entries, conflicts, shops, withoutConfirmation);
	}

	/**
	 * {@return the file text} A {@code java.util.Properties} file written by hand rather than by
	 * {@code Properties.store}, for two reasons that matter to a file kept under version control:
	 * store writes its entries in hash order and stamps the current date into a comment, so the same
	 * captures would produce a different file every run and every regeneration would look like a
	 * change.
	 */
	public static String render(Result result, String provenance) {
		StringBuilder out = new StringBuilder();

		out.append("# EMC Shop Scribe — built-in sign-name dictionary\n");
		out.append("#\n");
		out.append("# EMC abbreviates item names to fit a sign; this maps the shorthand to the item.\n");
		out.append("# Every pair here was confirmed by a container that was open at the time — none is\n");
		out.append("# a guess — and the names are MINECRAFT's own, never any other program's (D-06/D-27).\n");
		out.append("# With EMC Shopkeeper's items.xml loaded the mod upgrades these to its spellings.\n");
		out.append("#\n");
		out.append("# Generated by `gradlew seedDictionary`; edit that pass, not this file.\n");
		out.append("# ").append(provenance).append("\n");
		out.append("# ").append(result.entries().size()).append(" names from ")
				.append(result.shops()).append(" shop signs.\n");
		out.append("\n");

		for (Map.Entry<String, String> entry : new TreeMap<>(result.entries()).entrySet()) {
			out.append(escapeKey(entry.getKey())).append('=').append(escapeValue(entry.getValue())).append('\n');
		}

		return out.toString();
	}

	/**
	 * The distinct item types in the record's container, each with its id's name form as an alias
	 * (D-40) — the log records both, so the seeding pass reads a container exactly as the live capture
	 * path does.
	 */
	private static List<CatalogItem> itemsOf(CaptureRecord record) {
		Map<String, CatalogItem> byName = new LinkedHashMap<>();

		for (CaptureRecord.ItemStack stack : record.container().contents()) {
			if (stack != null && stack.name() != null && !stack.name().isBlank()) {
				byName.putIfAbsent(stack.name(), CatalogItem.ofGameItem(stack.name(), stack.id()));
			}
		}

		return new ArrayList<>(byName.values());
	}

	/** Properties keys end at the first unescaped space, {@code =} or {@code :}. */
	private static String escapeKey(String key) {
		StringBuilder out = new StringBuilder(key.length());

		for (int i = 0; i < key.length(); i++) {
			char c = key.charAt(i);

			if (c == ' ' || c == '=' || c == ':' || c == '\\' || c == '#' || c == '!') {
				out.append('\\');
			}

			out.append(c);
		}

		return out.toString();
	}

	/** Values run to the end of the line; only a backslash and a leading space need saying twice. */
	private static String escapeValue(String value) {
		String escaped = value.replace("\\", "\\\\");
		return escaped.startsWith(" ") ? "\\" + escaped : escaped;
	}
}
