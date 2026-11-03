package com.github.polymertim.emcshopscribe.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Resolves a sign's item text to a catalog item (docs/specs/sign-grammar.md §4):
 * exact → learned dictionary → word-alignment inference. Never silently guesses:
 * ties surface as AMBIGUOUS, misses as UNRESOLVED.
 *
 * The inference model comes from ground truth (research/sign-ground-truth.md §Derived
 * rules): EMC's shorthand keeps word order, may DROP whole words ("Stained", "Lazuli"),
 * and every abbreviated token is a first-letter-preserving subsequence of its source
 * word ("Tcotta" ⊆ "Terracotta", "Dpslt" ⊆ "Deepslate").
 */
public final class NameResolver {

	/**
	 * Sign texts known to be identity-lossy on EMC (ground truth A4): EMC renders many
	 * distinct items with this exact text, AND the catalog also contains a generic item
	 * of the same name — so an exact hit would silently mislabel. Demoted to AMBIGUOUS.
	 * Grows as more lossy renderings are discovered (normalized form).
	 */
	private static final Set<String> KNOWN_LOSSY_SIGN_NAMES = Set.of("splash potion");

	private final Catalog catalog;
	private final LearnedDictionary learned;

	public NameResolver(Catalog catalog, LearnedDictionary learned) {
		this.catalog = catalog;
		this.learned = learned;
	}

	public Resolution resolve(String itemText) {
		if (itemText == null || itemText.isBlank()) {
			return Resolution.unresolved("no item text");
		}
		String norm = Catalog.normalize(itemText);
		if (norm.startsWith("#")) {
			return Resolution.custom();
		}
		Optional<CatalogItem> exactHit = catalog == null ? Optional.empty() : catalog.exact(norm);
		if (exactHit.isPresent()) {
			if (KNOWN_LOSSY_SIGN_NAMES.contains(norm)) {
				List<String> family = new ArrayList<>();
				for (CatalogItem item : catalog.items()) {
					if (Catalog.normalize(item.name()).startsWith(norm)) {
						family.add(item.name());
					}
				}
				return Resolution.ambiguous(family, "identity-lossy sign name (ground truth A4) — container confirmation required");
			}
			return Resolution.exact(exactHit.get().name());
		}

		if (learned != null) {
			Optional<String> taught = learned.lookup(norm);
			if (taught.isPresent()) {
				// prefer the canonical spelling if the taught name is (an alias of) a catalog item
				return Resolution.learned(canonical(taught.get()));
			}
		}

		// Without a catalog there is nothing left to infer against — the dictionary above was the
		// only thing that could have known, and inference needs a vocabulary to search.
		//
		// This check used to sit at the TOP of the method, which made the whole dictionary
		// unreachable for anyone without EMC Shopkeeper's items.xml (found while seeding the shipped dictionary): a player
		// could confirm a name from their own barrel, have it written to their dictionary, and still
		// be told the next sign was unresolvable. It also made the shipped seed inert for precisely
		// the installs it exists to help. The catalog is optional (D-06); remembering is not.
		if (catalog == null) {
			return Resolution.unresolved("no catalog available (raw sign text kept)");
		}

		return infer(norm);
	}

	/**
	 * {@return the resolution for a sign whose container contents are known} The self-improving loop
	 * of spec §4 step 4 / capture-and-export.md §1 step 5.
	 *
	 * <p>The container is tried <b>first</b>, not last: matching the sign text against the handful of
	 * item types actually inside it is both far more reliable than guessing across 1,878 catalog
	 * names and the only way to resolve identity-lossy signs like {@code Splash Potion}. A unique
	 * match ⇒ {@code CONFIRMED}, and the pair is taught to the learned dictionary so the same sign
	 * resolves next time even when the container is not open.
	 *
	 * <p>This also handles the several-signs-one-container case (D-19): each sign is matched against
	 * the same contents, and two signs selling two different items each confirm their own. When the
	 * container cannot decide — nothing matches, or several items match equally — it falls back to
	 * the ordinary catalog pipeline and says so, rather than picking something from the container
	 * because it happened to be there.
	 *
	 * @param containerItemNames display names of the distinct item types in the linked container
	 */
	public Resolution resolveWithContainer(String itemText, Collection<String> containerItemNames) {
		if (containerItemNames == null) {
			return resolve(itemText);
		}

		List<CatalogItem> present = new ArrayList<>();

		for (String name : new LinkedHashSet<>(containerItemNames)) {
			if (name != null && !name.isBlank()) {
				present.add(CatalogItem.of(name));
			}
		}

		return resolveWithContainerItems(itemText, present);
	}

	/**
	 * {@return the resolution, given the container's items with every name form they answer to}
	 *
	 * <p>The same rule as above; this is the form the capture path uses, because the game knows more
	 * about an item than its display name. Each item arrives as its display name plus the form implied
	 * by its Minecraft id ({@link CatalogItem#ofGameItem}), which is how a sign reading
	 * {@code Gold Block} confirms against a barrel the game calls {@code Block of Gold}.
	 */
	public Resolution resolveWithContainerItems(String itemText, List<CatalogItem> containerItems) {
		if (itemText == null || itemText.isBlank() || containerItems == null || containerItems.isEmpty()) {
			return resolve(itemText);
		}

		List<CatalogItem> present = List.copyOf(containerItems);

		if (present.isEmpty()) {
			return resolve(itemText);
		}

		// A resolver over the container's own contents: same matching rules, a catalog of a few
		// items. No dictionary — a confirmation must come from what is in the box, not from memory.
		Resolution inBox = new NameResolver(new Catalog(present), null).resolve(itemText);
		Resolution fallback = resolve(itemText);

		if (inBox.item() != null) {
			String canonical = canonical(inBox.item());
			String overruled = overruledSignName(itemText, fallback, inBox, canonical, inBox.item());

			if (overruled == null) {
				if (learned != null) {
					learned.teach(itemText, canonical);
				}
				return Resolution.confirmed(canonical);
			}

			return new Resolution(fallback.status(), fallback.item(), fallback.candidates(), overruled);
		}

		String why = inBox.status() == Resolution.Status.AMBIGUOUS
				? "container holds several items the sign text could name"
				: "no item in the container matches the sign text";

		return new Resolution(fallback.status(), fallback.item(), fallback.candidates(),
				fallback.note() == null ? why : fallback.note() + "; " + why);
	}

	/**
	 * {@return why the container's answer must not be taken, or null when it may be} The rule EMC's
	 * own behaviour forces (D-29).
	 *
	 * <p>An EMC shop sign carries a configured item of its own and <b>will only ever sell that item</b>
	 * out of the linked container; contents that do not match it are not stock, they are an out-of-stock
	 * shop. So the container may <b>confirm or disambiguate</b> what the sign's text could name — that is
	 * the whole point of container-first resolution (D-05), and the only way to read {@code Splash
	 * Potion} or {@code Dpslt Lapis Ore} — but it may never <b>replace</b> the sign's item with a
	 * different one.
	 *
	 * <p>The line is drawn at <b>how</b> the container matched, which is the distinction the first real
	 * shop turned on. A sign reading {@code Honey Block} — itself an exact catalog item — sat on a barrel
	 * of Honeycomb Blocks, and word-alignment inference "matched" it because {@code honey} is a
	 * first-letter-preserving subsequence of {@code honeycomb}. That is a guess overruling a certainty,
	 * and it was reported as CONFIRMED. An <i>exact</i> container hit is a different thing entirely: two
	 * independent sources naming the same item, which still confirms.
	 */
	private static String overruledSignName(String itemText, Resolution fallback, Resolution inBox,
			String canonical, String containerName) {
		boolean signIsCertain = fallback.status() == Resolution.Status.EXACT
				|| fallback.status() == Resolution.Status.LEARNED;
		boolean containerGuessed = inBox.status() == Resolution.Status.INFERRED;

		if (!signIsCertain || !containerGuessed || canonical.equalsIgnoreCase(fallback.item())) {
			return null;
		}

		if (isTruncationOf(itemText, canonical) || isTruncationOf(itemText, containerName)) {
			return null;
		}

		return "the container holds " + canonical + ", not " + fallback.item()
				+ " — on EMC a sign only sells its own item, so this shop has nothing to sell";
	}

	/**
	 * {@return whether the sign text is the container's item name with the end lopped off}
	 *
	 * <p>The discriminator that keeps the D-29 rule from crying wolf, and it was found by replaying
	 * the owner's 229 real captures rather than reasoned out. Two shops look identical to the code —
	 * an exact catalog name on the sign, a <i>different</i> catalog item inferred from the container —
	 * and only one of them is a mismatch:
	 *
	 * <ul>
	 *   <li>{@code Honey Block} over a barrel of <b>Honeycomb Block</b>. Two unrelated items that
	 *       happen to match because {@code honey} is a subsequence of {@code honeycomb}. A real
	 *       mismatch: those barrels were cross-stocked and neither shop could sell.</li>
	 *   <li>{@code Red Nether Brick} over a barrel of <b>Red Nether Bricks</b> (catalogued as Red
	 *       Nether Brick Block). EMC's shorthand dropping the end of the name — an ordinary shop that
	 *       sells perfectly well, and warning about it would be a false alarm on a working shop.</li>
	 * </ul>
	 *
	 * <p>Dropping words off the end is EMC's documented shorthand (ground truth §Derived rules), so a
	 * sign text that is a prefix of what the container holds is an abbreviation of it, not a
	 * contradiction of it. Abbreviation <i>inside</i> a word is not covered, which is the point.
	 */
	private static boolean isTruncationOf(String signText, String itemName) {
		return itemName != null && Catalog.normalize(itemName).startsWith(Catalog.normalize(signText));
	}

	/**
	 * Prefers the catalog's spelling of an item the container reported by its in-game name — the rename
	 * that makes stock counting work at all, since a record says {@code Lime Glass} where the container
	 * says {@code Lime Stained Glass} (D-23).
	 *
	 * <p><b>Known limitation, and deliberately not guarded against here.</b> The rename follows the
	 * catalog's aliases, so a wrong alias moves an item to a different one: Shopkeeper's
	 * {@code items.xml} lists {@code Melon} as EMC's name for <b>Melon Slice</b>, and the owner
	 * disproved that in game on 2026-08-11 (a slice sign renders {@code Melon Slice}), so a barrel of
	 * melon <i>blocks</i> — which Minecraft calls {@code Melon} — exports as slices. A guard was
	 * written and then <b>reverted</b>: refusing the rename for "generic" names broke {@code Clay},
	 * where the identical-looking alias is correct, and no name-based rule can tell the two apart.
	 * Nothing is gained by half-fixing it either — Shopkeeper's own importer applies the same alias, so
	 * writing Minecraft's name into the CSV lands on Melon Slice regardless. The fix belongs in the
	 * catalog, which the owner maintains.
	 */
	private String canonical(String itemName) {
		return catalog == null ? itemName : catalog.exact(itemName).map(CatalogItem::name).orElse(itemName);
	}

	// ------------------------------------------------------- inference

	/**
	 * How well one name fits the sign. {@code wholeWords} and {@code prefixes} only ever break a tie
	 * (D-52): of two names that fit equally, the one where more of the sign's words are whole words wins,
	 * then the one where more are the start of their word. So {@code Flow Pattern} is Flow rather than
	 * Flower, {@code Smth Stone Slab} is Smooth Stone rather than Smooth Sandstone, and {@code We Copper
	 * Grate} is Weathered rather than Waxed. A tie that survives both ({@code W Chisel Copper}) stays
	 * ambiguous.
	 */
	private record Score(boolean lastWordConsumed, int skippedWords, int wholeWords, int prefixes) {
		boolean betterThan(Score o) {
			if (lastWordConsumed != o.lastWordConsumed) {
				return lastWordConsumed;
			}
			if (skippedWords != o.skippedWords) {
				return skippedWords < o.skippedWords;
			}
			if (wholeWords != o.wholeWords) {
				return wholeWords > o.wholeWords;
			}
			return prefixes > o.prefixes;
		}

		boolean sameAs(Score o) {
			return lastWordConsumed == o.lastWordConsumed && skippedWords == o.skippedWords
					&& wholeWords == o.wholeWords && prefixes == o.prefixes;
		}
	}

	private Resolution infer(String norm) {
		String[] tokens = norm.split(" ");
		Map<String, Score> bestPerItem = new LinkedHashMap<>();
		for (CatalogItem item : catalog.items()) {
			Score best = null;
			for (String nameForm : nameForms(item)) {
				String[] words = Catalog.normalize(nameForm).split(" ");
				if (tokens.length > words.length || !aligns(tokens, words, tokens.length, words.length)) {
					continue;
				}
				boolean last = matches(tokens[tokens.length - 1], words[words.length - 1])
						&& aligns(tokens, words, tokens.length - 1, words.length - 1);
				// A one-word sign must be the name's last word (D-52). Otherwise "Cold" became Cobbled
				// Deepslate and "Warm" a Warm Ocean Ruins Map: one short word fits too much to mean anything.
				if (tokens.length == 1 && !last) {
					continue;
				}
				Score score = new Score(last, words.length - tokens.length,
						alignedCount(tokens, words, true), alignedCount(tokens, words, false));
				if (best == null || score.betterThan(best)) {
					best = score;
				}
			}
			if (best != null) {
				bestPerItem.put(item.name(), best);
			}
		}

		if (bestPerItem.isEmpty()) {
			return Resolution.unresolved("no catalog name aligns with the sign text");
		}
		String bestItem = null;
		Score bestScore = null;
		for (Map.Entry<String, Score> e : bestPerItem.entrySet()) {
			if (bestScore == null || e.getValue().betterThan(bestScore)) {
				bestItem = e.getKey();
				bestScore = e.getValue();
			}
		}
		List<String> topTier = new ArrayList<>();
		for (Map.Entry<String, Score> e : bestPerItem.entrySet()) {
			if (e.getValue().sameAs(bestScore)) {
				topTier.add(e.getKey());
			}
		}
		if (topTier.size() == 1) {
			return Resolution.inferred(bestItem, "word-alignment inference (skipped " + bestScore.skippedWords() + " word(s))");
		}
		return Resolution.ambiguous(topTier, "multiple catalog names align equally well");
	}

	private static List<String> nameForms(CatalogItem item) {
		if (item.aliases().isEmpty()) {
			return List.of(item.name());
		}
		List<String> forms = new ArrayList<>(item.aliases().size() + 1);
		forms.add(item.name());
		forms.addAll(item.aliases());
		return forms;
	}

	/** Greedy in-order alignment of the first tLen tokens onto the first wLen words (skips allowed). */
	private static boolean aligns(String[] tokens, String[] words, int tLen, int wLen) {
		int wi = 0;
		for (int ti = 0; ti < tLen; ti++) {
			while (wi < wLen && !matches(tokens[ti], words[wi])) {
				wi++;
			}
			if (wi >= wLen) {
				return false;
			}
			wi++;
		}
		return true;
	}

	/**
	 * {@return how many tokens are the whole word, or the start of the word, the same greedy alignment
	 * gives them}
	 */
	private static int alignedCount(String[] tokens, String[] words, boolean whole) {
		int wi = 0;
		int count = 0;
		for (String token : tokens) {
			while (wi < words.length && !matches(token, words[wi])) {
				wi++;
			}
			if (wi >= words.length) {
				return count;
			}
			if (whole ? words[wi].equals(token) : words[wi].startsWith(token)) {
				count++;
			}
			wi++;
		}
		return count;
	}

	/** Token matches a word iff same first letter and token is a subsequence of the word. */
	private static boolean matches(String token, String word) {
		if (token.isEmpty() || word.isEmpty() || token.charAt(0) != word.charAt(0)) {
			return false;
		}
		int i = 0;
		for (int j = 0; j < word.length() && i < token.length(); j++) {
			if (token.charAt(i) == word.charAt(j)) {
				i++;
			}
		}
		return i == token.length();
	}
}
