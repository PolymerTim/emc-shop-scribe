package com.github.polymertim.emcshopscribe.core;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses one EMC shop sign's front face into a {@link ParsedSign}.
 *
 * Grammar: docs/specs/sign-grammar.md — the FINALIZED server-rendered forms
 * (research/sign-ground-truth.md), not the wiki's typed skeleton. Typed-but-
 * unfinalized signs deliberately classify as NOT_SHOP.
 *
 * Pure Java; no Minecraft imports (ARCHITECTURE rule).
 */
public final class ShopSignParser {

	private static final Pattern OWNER = Pattern.compile("[A-Za-z0-9_]{1,16}");
	private static final Pattern QTY_PLAIN = Pattern.compile("\\d{1,9}");
	private static final Pattern PENDING = Pattern.compile("#+\\s*pending\\s*#+", Pattern.CASE_INSENSITIVE);
	// Finalized CHOOSE signs render "[CHOOSE]" (OQ4); the wiki's un-bracketed typed
	// spelling stays accepted, so the brackets are stripped before matching rather than required.
	private static final Pattern CHOOSE = Pattern.compile("choose(?:\\s+\\d+(?:\\s*-\\s*\\d+)?)?", Pattern.CASE_INSENSITIVE);
	// Finalized price-line forms (ground truth): "B 128" · ": 1K S" / "1K S" · "B 10K : 1K S"
	private static final Pattern PRICE_DUAL = Pattern.compile("[Bb]\\s+(.+?)\\s*:\\s*(.+?)\\s+[Ss]");
	private static final Pattern PRICE_BUY = Pattern.compile("[Bb]\\s+(.+)");
	private static final Pattern PRICE_SELL = Pattern.compile(":?\\s*(.+?)\\s+[Ss]");
	// Amounts: whole rupees, or metric-abbreviated (1K, 10K, 1M; decimals only with a suffix)
	private static final Pattern AMOUNT_PLAIN = Pattern.compile("\\d{1,12}");
	private static final Pattern AMOUNT_METRIC = Pattern.compile("(\\d{1,12}(?:\\.\\d+)?)([KkMm])");

	private ShopSignParser() {
	}

	public static ParsedSign parse(SignInput in) {
		List<String> notes = new ArrayList<>();
		String l1 = norm(line(in, 0));
		String l2 = norm(line(in, 1));
		String l3 = norm(line(in, 2));
		String l4 = norm(line(in, 3));

		if (!OWNER.matcher(l1).matches()) {
			return notShop(notes, "line 1 is not a username");
		}
		Integer qty = parseQty(l2, notes);
		if (qty == null) {
			return notShop(notes, "line 2 is not a lot quantity");
		}
		Price[] prices = parsePriceLine(l3, notes);
		if (prices == null) {
			return notShop(notes, "line 3 is not a finalized price line");
		}
		addStyleNotes(in, notes);

		if (PENDING.matcher(l4).matches()) {
			return new ParsedSign(ParsedSign.Kind.PENDING, l1, qty, prices[0], prices[1], null, List.copyOf(notes));
		}
		if (CHOOSE.matcher(unbracket(l4)).matches()) {
			return new ParsedSign(ParsedSign.Kind.CHOOSE, l1, qty, prices[0], prices[1], l4, List.copyOf(notes));
		}
		if (l4.isEmpty()) {
			return notShop(notes, "line 4 has no item text");
		}
		return new ParsedSign(ParsedSign.Kind.SHOP, l1, qty, prices[0], prices[1], l4, List.copyOf(notes));
	}

	// ---------------------------------------------------------------- helpers

	private static String line(SignInput in, int i) {
		return in.front() != null && in.front().size() > i && in.front().get(i) != null ? in.front().get(i) : "";
	}

	/** Trim and collapse internal whitespace — sign text is short and space-tolerant. */
	private static String norm(String s) {
		return s.trim().replaceAll("\\s+", " ");
	}

	/** Strips one matched pair of square brackets, so `[CHOOSE]` and `choose` test the same. */
	private static String unbracket(String s) {
		return s.length() > 1 && s.startsWith("[") && s.endsWith("]") ? s.substring(1, s.length() - 1).trim() : s;
	}

	private static ParsedSign notShop(List<String> notes, String reason) {
		notes.add(reason);
		return new ParsedSign(ParsedSign.Kind.NOT_SHOP, null, null, null, null, null, List.copyOf(notes));
	}

	private static Integer parseQty(String l2, List<String> notes) {
		if (QTY_PLAIN.matcher(l2).matches()) {
			long v = Long.parseLong(l2);
			return v >= 1 && v <= Integer.MAX_VALUE ? (int) v : null;
		}
		// Metric-abbreviated lot quantity: never observed, accepted defensively (OQ6).
		Price p = parseAmount(l2, new ArrayList<>());
		if (p != null && !p.free() && p.amount() >= 1 && p.amount() <= Integer.MAX_VALUE) {
			notes.add("lot quantity was metric-abbreviated (unverified form, OQ6)");
			return (int) p.amount();
		}
		return null;
	}

	/** Returns {buy, sell} (either may be null) or null when the line is not a price line. */
	private static Price[] parsePriceLine(String l3, List<String> notes) {
		Matcher dual = PRICE_DUAL.matcher(l3);
		if (dual.matches()) {
			Price buy = parseAmount(dual.group(1), notes);
			Price sell = parseAmount(dual.group(2), notes);
			return buy != null && sell != null ? new Price[] { buy, sell } : null;
		}
		Matcher buyOnly = PRICE_BUY.matcher(l3);
		if (buyOnly.matches()) {
			Price buy = parseAmount(buyOnly.group(1), notes);
			if (buy != null) {
				return new Price[] { buy, null };
			}
			// fall through: a leading B with a non-amount is not rescued by the sell form
			return null;
		}
		Matcher sellOnly = PRICE_SELL.matcher(l3);
		if (sellOnly.matches()) {
			Price sell = parseAmount(sellOnly.group(1), notes);
			return sell != null ? new Price[] { null, sell } : null;
		}
		return null;
	}

	private static Price parseAmount(String raw, List<String> notes) {
		String s = raw.trim();
		if (s.equalsIgnoreCase("FREE")) {
			return Price.FREE_PRICE;
		}
		if (s.length() > 1 && (s.endsWith("r") || s.endsWith("R"))) {
			// wiki-era "100r" — tolerated, not observed on finalized signs (T24 [unv])
			s = s.substring(0, s.length() - 1);
			notes.add("tolerated trailing 'r' on amount");
		}
		if (AMOUNT_PLAIN.matcher(s).matches()) {
			return Price.of(Long.parseLong(s));
		}
		Matcher m = AMOUNT_METRIC.matcher(s);
		if (m.matches()) {
			BigDecimal mult = m.group(2).equalsIgnoreCase("k") ? BigDecimal.valueOf(1_000) : BigDecimal.valueOf(1_000_000);
			BigDecimal v = new BigDecimal(m.group(1)).multiply(mult);
			if (v.stripTrailingZeros().scale() > 0) {
				return null; // fractional rupees are not a thing
			}
			if (m.group(1).contains(".")) {
				notes.add("decimal metric amount (unverified form, OQ3)");
			}
			return Price.of(v.longValueExact());
		}
		return null;
	}

	/**
	 * Ground truth: buy renders green, sell renders red — style presence raises confidence only.
	 *
	 * <p><b>Colour is never a gate</b>, and that is not merely defensive: EMC added the price
	 * styling a few years ago and never retro-fitted it, so shop signs older than that render in
	 * plain black and still work (2026-07-26 observation, sign-grammar.md §3.4, test rows T31/T32).
	 * An uncoloured price line is therefore recorded as its own note — distinguishable from "the
	 * capture path gave us no styles at all", which is a different and more suspicious thing.
	 */
	private static void addStyleNotes(SignInput in, List<String> notes) {
		if (in.frontRuns() == null || in.frontRuns().size() < 3 || in.frontRuns().get(2) == null) {
			notes.add("no style info on price line (accepted; lower confidence)");
			return;
		}
		boolean anyColor = false;

		for (StyledRun run : in.frontRuns().get(2)) {
			if (run.color() == null) {
				continue;
			}
			anyColor = true;
			String c = run.color().toLowerCase();
			if (c.contains("green") && !notes.contains("price line has green (buy) styling")) {
				notes.add("price line has green (buy) styling");
			}
			if (c.contains("red") && !notes.contains("price line has red (sell) styling")) {
				notes.add("price line has red (sell) styling");
			}
		}

		if (!anyColor) {
			notes.add("price line carries no colour (sign predates EMC's colour formatting; still a valid shop)");
		}
	}
}
