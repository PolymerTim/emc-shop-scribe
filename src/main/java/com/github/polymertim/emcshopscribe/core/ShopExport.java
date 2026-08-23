package com.github.polymertim.emcshopscribe.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.UnaryOperator;

/**
 * Turns the capture log into the answer to "what does my shop stock and charge?"
 * (docs/specs/capture-and-export.md §6). The log is the source of truth and this is a derived view
 * (D-08): nothing here writes, edits or forgets a record — it aggregates a history of container-opens
 * into one row per item, which is the shape {@link ShopkeeperCsv} needs.
 *
 * <p>Four rules do the work, and each of them exists because getting it wrong would put a wrong
 * number in front of the owner:
 *
 * <ul>
 *   <li><b>Latest capture wins per shop</b>, and a shop is a <i>sign</i> and its container, not a
 *       container alone (D-19): two signs sharing one barrel are two shops, and keying on the
 *       container would silently throw one of them away.</li>
 *   <li><b>Stock is counted per container, once</b>, no matter how many signs point at it. The count
 *       is of the row's own item, so a barrel holding two shops' goods contributes its stone to the
 *       stone row and its planks to the planks row, and nothing is counted twice.</li>
 *   <li><b>An untagged capture is not a second shop.</b> The sub-server tag can be missing (D-18 —
 *       single-player, or a header EMC restyles), and if it were part of the key a shop captured
 *       once with a tag and once without would export as two shops and double its stock. Captures
 *       with no tag are attributed to the server last seen at those coordinates.</li>
 *   <li><b>The largest lot supplies the row's price</b> (D-31, 2026-08-11). When several signs sell
 *       one item at different tiers — 1 for 10r, 16 for 120r — the row takes its lot size and both
 *       prices from the biggest lot, and the warning names every tier. Newest-wins was not a rule
 *       here: two signs on one container are captured milliseconds apart in arbitrary order.</li>
 *   <li><b>A row must be worth importing.</b> Only resolutions that name an item get a row
 *       (INFERRED behind {@code export.includeInferred}); everything else goes to the unresolved
 *       list, which the owner fixes by opening that container while recording — which confirms the
 *       name and teaches the dictionary.</li>
 * </ul>
 *
 * <p><b>The catalog gets a say in the counting.</b> A record's resolved item is the catalog's
 * spelling ("Lime Glass") while the container reports Minecraft's ("Lime Stained Glass"), so
 * matching stock by name alone would find nothing for exactly the items EMC abbreviates. The
 * {@code canonical} operator maps a container's name through the same catalog the resolver used;
 * without a catalog it is the identity, which is right, because then both sides are the game's own
 * names.
 */
public final class ShopExport {

	private ShopExport() {
	}

	/**
	 * What the export is allowed to include.
	 *
	 * @param accounts        the player's account names; a shop sign owned by someone else is not
	 *                        this player's shop and is left out. An <b>empty</b> set means "no
	 *                        account is known", and then nothing is filtered on ownership.
	 * @param includeInferred whether rows whose item name was worked out rather than matched are
	 *                        exported ({@code export.includeInferred}, default true)
	 * @param scope           how much of the log this export covers ({@link ExportScope}, D-32);
	 *                        captures before its {@code since} are left out and counted. Chosen by
	 *                        the caller rather than derived here, because "which stocktaking session
	 *                        is this?" is a question only the running client can answer
	 * @param now             the moment the export is made (a parameter so it can be tested)
	 */
	public record Options(Set<String> accounts, boolean includeInferred, ExportScope.Scope scope, Instant now) {

		public Options {
			accounts = lowered(accounts);
			scope = scope == null ? ExportScope.everything() : scope;
		}

		public static Options of(Config config, String login, ExportScope.Scope scope, Instant now) {
			return new Options(config.accountsFor(login), config.exportIncludeInferred(), scope, now);
		}
	}

	/**
	 * One exported item: everything {@link ShopkeeperCsv} writes, in the types it came in, so the
	 * formatting decisions stay in the writer and the aggregation decisions stay here.
	 *
	 * @param stockUnmatched the row's item was not found in a container that was not empty — the
	 *                       quantity is a 0 that may be a name mismatch rather than an empty shop,
	 *                       and it is worth saying so out loud
	 */
	public record Row(String item, long quantity, Integer lotSize, Price buy, Price sell,
			Resolution.Status confidence, boolean stockLowerBound, boolean stockUnmatched,
			Instant capturedAt, List<Position> containers) {

		public Row {
			containers = List.copyOf(containers);
		}
	}

	/** A captured shop that could not be exported, in the words the owner needs to go and fix it. */
	public record Unresolved(String signText, String reason, String where, Instant when) {
	}

	/**
	 * What the export did, for the chat line and the file's own header.
	 *
	 * @param outOfScope captures the {@link ExportScope} left out — older than this session, or than
	 *                   the window that was asked for. Named for what it is since D-32: the export
	 *                   covers a stocktaking session, so "left out" is a statement about scope, not
	 *                   about a record having gone off.
	 */
	public record Summary(int records, int shops, int rows, int outOfScope, int foreign, int unresolved,
			List<String> warnings) {

		public Summary {
			warnings = List.copyOf(warnings);
		}
	}

	public record Result(List<Row> rows, List<Unresolved> unresolved, Summary summary) {

		public Result {
			rows = List.copyOf(rows);
			unresolved = List.copyOf(unresolved);
		}
	}

	/**
	 * {@return the export view of a capture history}
	 *
	 * @param canonical maps a container's item name to the catalog's spelling of it; null (or the
	 *                  identity) when no catalog is loaded — see the class note on counting
	 */
	public static Result build(List<CaptureRecord> records, Options options, UnaryOperator<String> canonical) {
		UnaryOperator<String> spelling = canonical == null ? UnaryOperator.identity() : canonical;
		List<String> warnings = new ArrayList<>();

		List<CaptureRecord> usable = new ArrayList<>();
		int outOfScope = 0;
		Instant cutoff = options.scope().since();

		for (CaptureRecord record : records) {
			if (record.mode() != CaptureRecord.Mode.CONTAINER || record.container() == null
					|| record.parse() == null || record.parse().kind() != ParsedSign.Kind.SHOP) {
				continue;
			}

			if (cutoff != null && record.ts() != null && record.ts().isBefore(cutoff)) {
				outOfScope++;
				continue;
			}

			usable.add(record);
		}

		Map<Coordinates, String> serverAt = serversByCoordinates(usable, warnings);
		Map<ShopKey, CaptureRecord> shops = new LinkedHashMap<>();
		Map<Place, CaptureRecord> containers = new LinkedHashMap<>();

		for (CaptureRecord record : usable) {
			Place place = placeOf(record, serverAt);
			keepLatest(shops, new ShopKey(place, record.sign() == null ? null : record.sign().pos()), record);
			keepLatest(containers, place, record);
		}

		List<Unresolved> unresolved = new ArrayList<>();
		Map<String, Group> groups = new LinkedHashMap<>();
		int foreign = 0;

		for (Map.Entry<ShopKey, CaptureRecord> entry : shops.entrySet()) {
			CaptureRecord record = entry.getValue();

			if (!isMine(record, options.accounts())) {
				foreign++;
				continue;
			}

			String reason = whyNotExportable(record, options.includeInferred());

			if (reason != null) {
				unresolved.add(new Unresolved(record.parse().itemText(), reason, where(entry.getKey()), record.ts()));
				continue;
			}

			groups.computeIfAbsent(Catalog.normalize(record.resolve().item()), key -> new Group())
					.add(record, entry.getKey().container());
		}

		List<Row> rows = new ArrayList<>(groups.size());

		for (Group group : groups.values()) {
			rows.add(group.toRow(containers, spelling, warnings));
		}

		rows.sort(Comparator.comparing(Row::item, String.CASE_INSENSITIVE_ORDER));

		Summary summary = new Summary(records.size(), shops.size(), rows.size(), outOfScope, foreign,
				unresolved.size(), warnings);

		return new Result(rows, unresolved, summary);
	}

	// ---------------------------------------------------------------- the sub-server tag

	/**
	 * {@return the sub-server last seen at each set of coordinates} A capture with no tag belongs to
	 * the shop that is there, not to a second one — see the class note. Two different servers at one
	 * coordinate is possible (EMC's residences share a coordinate space across smp1…smp9), so those
	 * stay separate shops and the untagged captures are attributed to the most recent of them, with
	 * a warning: this is one of the few places the export has to choose rather than know.
	 */
	private static Map<Coordinates, String> serversByCoordinates(List<CaptureRecord> records, List<String> warnings) {
		Map<Coordinates, String> latest = new HashMap<>();
		Map<Coordinates, Instant> latestAt = new HashMap<>();
		Map<Coordinates, Set<String>> seen = new LinkedHashMap<>();
		Set<Coordinates> untagged = new LinkedHashSet<>();

		for (CaptureRecord record : records) {
			Coordinates where = new Coordinates(record.dim(), record.container().pos());

			if (record.server() == null) {
				untagged.add(where);
				continue;
			}

			seen.computeIfAbsent(where, key -> new TreeSet<>()).add(record.server());
			Instant at = latestAt.get(where);

			if (at == null || record.ts() == null || !record.ts().isBefore(at)) {
				latest.put(where, record.server());
				latestAt.put(where, record.ts());
			}
		}

		for (Map.Entry<Coordinates, Set<String>> entry : seen.entrySet()) {
			if (entry.getValue().size() > 1 && untagged.contains(entry.getKey())) {
				warnings.add("captures at " + entry.getKey() + " came from more than one server ("
						+ String.join(", ", entry.getValue()) + "); the ones with no server tag were counted as "
						+ latest.get(entry.getKey()));
			}
		}

		return latest;
	}

	private static Place placeOf(CaptureRecord record, Map<Coordinates, String> serverAt) {
		Coordinates where = new Coordinates(record.dim(), record.container().pos());
		String server = record.server() == null ? serverAt.get(where) : record.server();
		return new Place(where.dim(), server, where.pos());
	}

	// ---------------------------------------------------------------- what gets a row

	/**
	 * The same rule the capture path uses ({@link Ownership}, D-36) — deliberately shared, because a
	 * capture filter and an export filter that disagreed would be a policy bug rather than a cosmetic
	 * one. This one still matters after D-36: the log may hold foreign shops recorded before the
	 * filter existed.
	 */
	private static boolean isMine(CaptureRecord record, Set<String> accounts) {
		return Ownership.isMine(record.parse().owner(), accounts);
	}

	/** {@return why this shop cannot be a row, or null when it can} */
	private static String whyNotExportable(CaptureRecord record, boolean includeInferred) {
		Resolution resolve = record.resolve();

		if (resolve == null || resolve.item() == null || resolve.item().isBlank()) {
			if (resolve != null && resolve.status() == Resolution.Status.AMBIGUOUS) {
				return "the sign text could name several items (" + String.join(", ", resolve.candidates()) + ")";
			}

			if (resolve != null && resolve.status() == Resolution.Status.CUSTOM) {
				return "a custom-text sign — the item is not written on it";
			}

			return "the item name could not be worked out from the sign"
					+ (resolve == null || resolve.note() == null ? "" : " (" + resolve.note() + ")");
		}

		if (resolve.status() == Resolution.Status.INFERRED && !includeInferred) {
			return "the name was inferred, and " + Config.KEY_EXPORT_INCLUDE_INFERRED + " is off";
		}

		return null;
	}

	// ---------------------------------------------------------------- one item's shops

	/** The shops that sell one item — several signs, possibly several containers. */
	private static final class Group {

		private final List<CaptureRecord> shops = new ArrayList<>();
		private final Set<Place> places = new LinkedHashSet<>();
		private CaptureRecord newest;
		private CaptureRecord headline;

		void add(CaptureRecord record, Place place) {
			shops.add(record);
			places.add(place);

			if (newest == null || isAtLeastAsRecent(record, newest)) {
				newest = record;
			}

			if (headline == null || outranksForPrice(record, headline)) {
				headline = record;
			}
		}

		/**
		 * {@return true when this capture should supply the row's lot size and price} <b>The largest
		 * lot wins</b> (D-31, the owner's call). Two signs on one container selling the same item at
		 * different tiers — 1 for 10r and 16 for 120r — is a common EMC pattern, and the CSV has one
		 * lot and one price per item, so one tier has to be chosen. It used to be the newest capture,
		 * which for two signs on one container is not a rule at all: they are written milliseconds
		 * apart in whatever order the signs were read, so the same shop could export 1 @ 10r today and
		 * 16 @ 120r tomorrow with nothing having changed.
		 *
		 * <p>A sign with no stated lot cannot outrank one that states a lot, and an actual tie falls
		 * back to the newest capture — which is the old behaviour, kept for the case it was right for:
		 * one shop whose price the owner changed.
		 */
		private static boolean outranksForPrice(CaptureRecord candidate, CaptureRecord current) {
			int lot = lotOf(candidate);
			int best = lotOf(current);

			return lot == best ? isAtLeastAsRecent(candidate, current) : lot > best;
		}

		private static int lotOf(CaptureRecord record) {
			Integer lot = record.parse().lotQty();
			return lot == null ? 0 : lot;
		}

		/** Equal or unknown timestamps count as "at least as recent", exactly as {@code keepLatest} does. */
		private static boolean isAtLeastAsRecent(CaptureRecord candidate, CaptureRecord current) {
			return candidate.ts() == null || current.ts() == null || !candidate.ts().isBefore(current.ts());
		}

		Row toRow(Map<Place, CaptureRecord> containers, UnaryOperator<String> canonical, List<String> warnings) {
			String item = newest.resolve().item();
			long quantity = 0;
			boolean lowerBound = false;
			boolean unmatched = false;
			List<Position> positions = new ArrayList<>(places.size());

			for (Place place : places) {
				CaptureRecord.ContainerSnapshot snapshot = containers.get(place).container();
				long counted = count(snapshot, item, canonical);

				quantity += counted;
				positions.add(snapshot.pos());
				lowerBound |= snapshot.feeder() && snapshot.full();

				if (counted == 0 && !snapshot.contents().isEmpty()) {
					unmatched = true;
					warnings.add("no " + item + " found in the container at " + snapshot.pos().x() + ","
							+ snapshot.pos().y() + "," + snapshot.pos().z()
							+ " — exported as 0 in stock; re-open it while recording to confirm the name");
				}
			}

			warnIfPricesDiffer(item, warnings);

			// The name and the moment come from the newest capture — that is what "how much is there
			// now" means — but the lot and both prices come from one sign, the largest lot (D-31).
			// Taking buy from one tier and sell from another would describe a shop that does not exist.
			return new Row(item, quantity, headline.parse().lotQty(), headline.parse().buy(), headline.parse().sell(),
					weakest(), lowerBound, unmatched, newest.ts(), positions);
		}

		/**
		 * The row speaks for every shop behind it, so it reports the <b>least</b> certain of their
		 * item names — a row is only as trustworthy as its weakest evidence.
		 */
		private Resolution.Status weakest() {
			Resolution.Status weakest = null;

			for (CaptureRecord shop : shops) {
				Resolution.Status status = shop.resolve().status();

				if (weakest == null || rank(status) > rank(weakest)) {
					weakest = status;
				}
			}

			return weakest;
		}

		private static int rank(Resolution.Status status) {
			return switch (status) {
				case CONFIRMED -> 0;
				case EXACT -> 1;
				case LEARNED -> 2;
				default -> 3;
			};
		}

		/**
		 * Two shops selling one item at different prices is legitimate — a bulk sign and a single sign
		 * on the same barrel is ordinary EMC shop design — but the CSV has one lot and one price per
		 * item, so the warning has to do the work the file cannot: <b>name every tier</b>, not only the
		 * one that was kept (D-31). Nothing is lost either way; the log and the full CSV carry them all.
		 */
		private void warnIfPricesDiffer(String item, List<String> warnings) {
			String kept = priceText(headline.parse());
			List<String> tiers = new ArrayList<>();
			tiers.add(kept);

			for (CaptureRecord shop : shops) {
				String text = priceText(shop.parse());

				if (!samePrice(shop.parse(), headline.parse()) && !tiers.contains(text)) {
					tiers.add(text);
				}
			}

			if (tiers.size() > 1) {
				warnings.add(item + " is sold at more than one price: " + String.join(", ", tiers)
						+ " — the file carries the largest lot (" + kept
						+ "); every price is in the full CSV and the log");
			}
		}

		private static boolean samePrice(ParsedSign a, ParsedSign b) {
			return Objects.equals(a.buy(), b.buy()) && Objects.equals(a.lotQty(), b.lotQty());
		}

		private static String priceText(ParsedSign parse) {
			if (parse.buy() == null) {
				return "no buy price";
			}

			String amount = parse.buy().free() ? "FREE" : parse.buy().amount() + "r";
			return parse.lotQty() == null || parse.lotQty() == 1 ? amount : amount + " per " + parse.lotQty();
		}
	}

	/**
	 * {@return how much of one item a container snapshot holds} Matched on the container's own name
	 * and on that name put through the catalog, because the record's item is the catalog's spelling —
	 * see the class note. A renamed stack keeps its count out of the total, which is the honest
	 * answer: the mod cannot tell someone's nicknamed stack from a different item.
	 */
	private static long count(CaptureRecord.ContainerSnapshot snapshot, String item, UnaryOperator<String> canonical) {
		long total = 0;

		for (CaptureRecord.ItemStack stack : snapshot.contents()) {
			String name = stack.name();

			if (name == null) {
				continue;
			}

			String canonicalName = canonical.apply(name);

			if (name.equalsIgnoreCase(item) || (canonicalName != null && canonicalName.equalsIgnoreCase(item))) {
				total += stack.count();
			}
		}

		return total;
	}

	// ---------------------------------------------------------------- keys and helpers

	/** A container's coordinates, before the sub-server tag is worked out. */
	private record Coordinates(String dim, Position pos) {

		@Override
		public String toString() {
			return pos.x() + "," + pos.y() + "," + pos.z() + " in " + dim;
		}
	}

	/** A container, once its sub-server is known: the same coordinates on smp2 are a different shop. */
	private record Place(String dim, String server, Position pos) {
	}

	/** A shop: one sign selling from one container (D-19 — the container alone is not enough). */
	private record ShopKey(Place container, Position sign) {
	}

	private static <K> void keepLatest(Map<K, CaptureRecord> into, K key, CaptureRecord record) {
		CaptureRecord existing = into.get(key);

		// Equal timestamps keep the later line: within one container-open the log is already in order.
		if (existing == null || existing.ts() == null || record.ts() == null || !record.ts().isBefore(existing.ts())) {
			into.put(key, record);
		}
	}

	private static String where(ShopKey key) {
		Position sign = key.sign();
		Place place = key.container();

		return "sign at " + position(sign) + ", container at " + position(place.pos())
				+ " (" + place.dim() + (place.server() == null ? "" : ", " + place.server()) + ")";
	}

	private static String position(Position pos) {
		return pos == null ? "unknown" : pos.x() + "," + pos.y() + "," + pos.z();
	}

	private static Set<String> lowered(Set<String> accounts) {
		Set<String> out = new LinkedHashSet<>();

		for (String account : accounts) {
			if (account != null && !account.isBlank()) {
				out.add(account.toLowerCase(Locale.ROOT));
			}
		}

		return Set.copyOf(out);
	}
}
