package com.github.polymertim.emcshopscribe.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;

/**
 * The one line the player sees in chat when a shop is captured (D-14).
 *
 * <p>It exists because a silent background mod is one the owner cannot sanity-check: the point of
 * this line is that restocking a shop and seeing the right item, the right price and the right stock
 * scroll past is proof the capture worked, without opening a file. It also gives an instant answer
 * to "is it recording right now?" — the lines stop when the switch goes off.
 *
 * <p>Text-only and in the core tree so it can be tested without a game; {@code …mod.ScribeFeedback}
 * puts it on screen. What earns a place on the line: the item, the price the way EMC states it
 * (amount per lot), the stock, and — only when there is one — a short warning about the two things
 * that would make a row wrong in an export: an item name that was guessed rather than confirmed,
 * and a link the priority rule had to break a tie for.
 */
public final class CaptureSummary {

	private CaptureSummary() {
	}

	/** {@return the chat line for one captured record}, with no catalog to match names through */
	public static String line(CaptureRecord record) {
		return line(record, UnaryOperator.identity());
	}

	/**
	 * {@return the line for a shop this mod refused to record because it is somebody else's} (D-36)
	 *
	 * <p>Said out loud rather than passed over in silence, for two reasons and the second is the real
	 * one. A container that opens, holds a working shop and produces nothing looks exactly like a mod
	 * that has stopped working, so the player deserves to know why. And this is the sentence the
	 * mod's permission rests on (D-28): the moment it matters is when someone opens a stranger's
	 * shop through a residence preview flag, and a mod that says *"not recorded — this shop is
	 * AnotherPlayer's"* is one whose behaviour a player can see for themselves rather than take on
	 * trust.
	 */
	public static String notMyShop(List<String> owners) {
		if (owners == null || owners.isEmpty()) {
			return "";
		}

		String whose = owners.size() == 1
				? owners.get(0) + "'s"
				: String.join(", ", owners.subList(0, owners.size() - 1)) + " and "
						+ owners.get(owners.size() - 1) + "'s";

		return "Not recorded — " + (owners.size() == 1 ? "this shop is " : "these shops are ") + whose
				+ ", and this mod only records your own.";
	}

	/**
	 * {@return the chat line for one captured record}
	 *
	 * @param canonical maps a container's item name to the catalog's spelling of it — without it the
	 *                  stock of exactly the items EMC abbreviates goes uncounted, because the record
	 *                  says "Lime Glass" where the container says "Lime Stained Glass"
	 */
	public static String line(CaptureRecord record, UnaryOperator<String> canonical) {
		StringBuilder line = new StringBuilder(item(record));
		String prices = prices(record.parse());

		if (!prices.isEmpty()) {
			line.append(" — ").append(prices);
		}

		UnaryOperator<String> names = canonical == null ? UnaryOperator.identity() : canonical;

		line.append(" — ").append(stock(record, names));

		List<String> warnings = warnings(record, names);

		if (!warnings.isEmpty()) {
			line.append(" (").append(String.join("; ", warnings)).append(")");
		}

		return line.toString();
	}

	/** {@return true when the line carries something the owner may want to act on} */
	public static boolean needsAttention(CaptureRecord record) {
		return needsAttention(record, UnaryOperator.identity());
	}

	/** {@return true when the line carries something the owner may want to act on} */
	public static boolean needsAttention(CaptureRecord record, UnaryOperator<String> canonical) {
		return !warnings(record, canonical == null ? UnaryOperator.identity() : canonical).isEmpty();
	}

	// ---------------------------------------------------------------- pieces

	/** The resolved catalog name when there is one; otherwise the sign's own shorthand. */
	private static String item(CaptureRecord record) {
		Resolution resolve = record.resolve();

		if (resolve != null && resolve.item() != null && !resolve.item().isBlank()) {
			return resolve.item();
		}

		String text = record.parse().itemText();
		return text == null || text.isBlank() ? "(no item on the sign)" : text;
	}

	/** Reads the way EMC states a price: "128r per 64" — the amount and the lot together. */
	private static String prices(ParsedSign parse) {
		List<String> parts = new ArrayList<>(2);

		if (parse.buy() != null) {
			parts.add("buy " + amount(parse.buy()) + per(parse.lotQty()));
		}

		if (parse.sell() != null) {
			parts.add("sell " + amount(parse.sell()) + per(parse.lotQty()));
		}

		return String.join(", ", parts);
	}

	private static String amount(Price price) {
		return price.free() ? "FREE" : String.format(Locale.ROOT, "%,d", price.amount()) + "r";
	}

	private static String per(Integer lotQty) {
		return lotQty == null || lotQty == 1 ? "" : " per " + lotQty;
	}

	/**
	 * The stock the shop actually sells, not the container's total: a barrel may hold two shops'
	 * goods (D-19). When the resolved item cannot be found among the contents — EMC's short names
	 * and Minecraft's display names are not always the same word — the container total is reported
	 * as such rather than passed off as this shop's stock.
	 */
	private static String stock(CaptureRecord record, UnaryOperator<String> canonical) {
		CaptureRecord.ContainerSnapshot container = record.container();

		if (container == null) {
			return "no container (sign only)";
		}

		Count count = count(record, canonical);
		String counted = count.found()
				? count.matched() + " in stock"
				: count.total() + " item" + (count.total() == 1 ? "" : "s") + " in the container";

		if (container.feeder() && container.full()) {
			counted += ", hopper-fed and full";
		}

		return counted;
	}

	/** How much of the sign's own item the container holds, and how much it holds altogether. */
	private record Count(long matched, long total, boolean found) {
	}

	private static Count count(CaptureRecord record, UnaryOperator<String> canonical) {
		Resolution resolve = record.resolve();
		String item = resolve == null ? null : resolve.item();
		long matched = 0;
		boolean found = false;
		long total = 0;

		for (CaptureRecord.ItemStack stack : record.container().contents()) {
			total += stack.count();

			String name = stack.name() == null ? null : canonical.apply(stack.name());

			if (item != null && stack.name() != null
					&& (stack.name().equalsIgnoreCase(item) || (name != null && name.equalsIgnoreCase(item)))) {
				matched += stack.count();
				found = true;
			}
		}

		return new Count(matched, total, found);
	}

	private static List<String> warnings(CaptureRecord record, UnaryOperator<String> canonical) {
		List<String> warnings = new ArrayList<>(3);
		Resolution resolve = record.resolve();
		Resolution.Status status = resolve == null ? null : resolve.status();

		if (status == null || status == Resolution.Status.UNRESOLVED || status == Resolution.Status.AMBIGUOUS
				|| status == Resolution.Status.CUSTOM) {
			warnings.add("item name not identified");
		} else if (status == Resolution.Status.INFERRED) {
			warnings.add("item name inferred, not confirmed");
		}

		if (record.linkAmbiguous()) {
			warnings.add("two containers qualified — check the stock");
		}

		if (sellsNothing(record, canonical)) {
			warnings.add("nothing in the container matches this sign — EMC will say out of stock");
		}

		return warnings;
	}

	/**
	 * {@return whether this shop cannot sell anything} An EMC sign only ever sells its own configured
	 * item, so a container holding none of it is an out-of-stock shop however full it looks (D-29).
	 *
	 * <p>It earns a warning of its own because it is invisible from the outside and expensive to leave
	 * alone: the owner's first real walk turned up two shops in exactly this state — a cross-stocked
	 * pair whose barrels had been swapped — and neither the sign nor the chat line said anything was
	 * wrong. An empty container is deliberately <b>not</b> this: a shop that has sold out is ordinary,
	 * and saying so on every empty barrel would train the owner to ignore the warning.
	 */
	private static boolean sellsNothing(CaptureRecord record, UnaryOperator<String> canonical) {
		Resolution resolve = record.resolve();

		if (record.container() == null || record.container().contents().isEmpty()
				|| resolve == null || resolve.item() == null) {
			return false;
		}

		return !count(record, canonical).found();
	}
}
