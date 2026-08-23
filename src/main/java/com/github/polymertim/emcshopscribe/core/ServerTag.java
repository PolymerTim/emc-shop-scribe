package com.github.polymertim.emcshopscribe.core;

import java.util.Locale;

/**
 * Which EMC sub-server the player is on, read out of the tab-list header (D-18,
 * docs/specs/capture-and-export.md §5).
 *
 * <p>EMC writes it there itself — {@code Empire Minecraft » SMP5}, {@code Empire Minecraft »
 * UTOPIA} (0.7's D1 screenshots) — and the client already holds that text, so the tag costs nothing
 * and sends nothing. It matters because a residence address is only unique <em>with</em> its
 * server: {@code 5496} on smp5 and {@code 5496} on utopia are different places.
 *
 * <p><b>Deliberately hard to fool.</b> The header must look like EMC's — the brand text and at
 * least one {@code »} — and the tag itself must be a single plain word. Anything else leaves the
 * record's {@code server} null, which is the honest answer for single-player, for another server
 * with a decorated header, and for the day EMC restyles this one. A wrong server tag would be worse
 * than none: it would file a shop under a residence address that belongs to someone else's town.
 */
public final class ServerTag {

	/** The last segment is a bare name like {@code smp5} or {@code utopia}, never a phrase. */
	private static final int MAX_LENGTH = 16;

	private ServerTag() {
	}

	/**
	 * {@return the sub-server name, lowercased, or null when this header does not name one}
	 *
	 * @param tabHeader the tab list's header text, plain (styling already stripped); may be null,
	 *                  blank, or several lines
	 */
	public static String parse(String tabHeader) {
		if (tabHeader == null) {
			return null;
		}

		for (String line : tabHeader.split("\n")) {
			String tag = parseLine(line);

			if (tag != null) {
				return tag;
			}
		}

		return null;
	}

	private static String parseLine(String line) {
		String text = line.strip();
		int separator = text.lastIndexOf('»');       // »

		if (separator < 0 || !text.toLowerCase(Locale.ROOT).contains("empire minecraft")) {
			return null;
		}

		String tag = text.substring(separator + 1).strip().toLowerCase(Locale.ROOT);

		if (tag.isEmpty() || tag.length() > MAX_LENGTH) {
			return null;
		}

		for (char c : tag.toCharArray()) {
			// Letters and digits only — smp1…smp9, utopia, and whatever EMC adds next. A space or
			// punctuation means this segment is a slogan, not a server name.
			if (!Character.isLetterOrDigit(c)) {
				return null;
			}
		}

		return tag;
	}
}
