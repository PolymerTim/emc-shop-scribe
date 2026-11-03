package com.github.polymertim.emcshopscribe.core;

import java.util.Locale;
import java.util.Optional;

/**
 * Reads EMC's {@code /res info} chat block as it scrolls past
 * (docs/specs/capture-and-export.md §5; format in research/sign-ground-truth.md D3):
 *
 * <pre>
 * ~~  Residence Info  ~~
 * Residence: FierendenMDS-2
 * Owner: FierendenMDS
 * Address: 5496
 * Derelict Status: In 30 days
 * …
 * </pre>
 *
 * <p><b>Passive by construction.</b> The mod never runs {@code /res info} — it cannot, since it
 * sends nothing (D-07). The player runs it when they want their captures tagged, and this reads the
 * answer off the chat they were shown anyway. That is also why the reader is a line-at-a-time state
 * machine rather than a block parser: chat arrives one message at a time.
 *
 * <p>The header line is matched on its words, not its decoration — the transcribed ground truth
 * shows {@code ~~  Residence Info  ~~} and the owner's own notes {@code ---  Residence Info  ---},
 * and EMC is free to restyle it again. Nothing is read until a header line appears, so a player
 * typing "Owner: someone" in chat cannot invent a residence.
 */
public final class ResidenceChat {

	/** Enough for the observed block (7 lines) plus room for EMC to add a line or two. */
	private static final int MAX_BLOCK_LINES = 16;

	private boolean inBlock;
	private int linesSeen;
	private String name;
	private String owner;
	private Integer address;

	/**
	 * Feeds one line of chat.
	 *
	 * @return the residence, once this line completed a block; empty otherwise
	 */
	public Optional<CaptureRecord.Residence> accept(String line) {
		String text = line == null ? "" : line.strip();

		if (isHeader(text)) {
			start();
			return Optional.empty();
		}

		if (!inBlock) {
			return Optional.empty();
		}

		if (++linesSeen > MAX_BLOCK_LINES) {
			return finish();
		}

		int colon = text.indexOf(':');

		if (colon < 1 || !isLabel(text.substring(0, colon))) {
			// The block ended — an unrelated chat line, or EMC's footer.
			return finish();
		}

		String label = text.substring(0, colon).strip().toLowerCase(Locale.ROOT);
		String value = text.substring(colon + 1).strip();

		switch (label) {
			case "residence" -> name = residenceOf(value);
			case "owner" -> owner = emptyToNull(value);
			case "address" -> address = digits(value);
			default -> {
				// Derelict Status, Area Flags, Your Flags, Player Flags — part of the block, none of
				// the mod's business. Read past them; they are not recorded anywhere.
			}
		}

		// The three fields the record wants come first and in this order, so a complete block is
		// usually done well before its last line.
		return name != null && owner != null && address != null ? finish() : Optional.empty();
	}

	/**
	 * {@return the residence a name belongs to} Standing in a sub-zone, {@code /res info} names it
	 * {@code Example-2.Storage}. The residence is the part before the dot, and a scan
	 * tags a whole plot with what it is told, so keeping the sub-zone would put its name on every sign
	 * on the plot (D-52). Residence names cannot contain a dot, which is why it is the separator.
	 */
	static String residenceOf(String value) {
		String name = emptyToNull(value);
		int dot = name == null ? -1 : name.indexOf('.');

		return dot > 0 ? name.substring(0, dot) : name;
	}

	/** {@return whatever the block held, if it ended without ever completing} */
	public Optional<CaptureRecord.Residence> flush() {
		return inBlock ? finish() : Optional.empty();
	}

	private void start() {
		inBlock = true;
		linesSeen = 0;
		name = null;
		owner = null;
		address = null;
	}

	private Optional<CaptureRecord.Residence> finish() {
		Optional<CaptureRecord.Residence> result = name == null
				? Optional.empty()
				: Optional.of(new CaptureRecord.Residence(name, owner, address));

		inBlock = false;
		name = null;
		owner = null;
		address = null;
		return result;
	}

	/** Matches the header by its words alone: strip everything that is not a letter or a space. */
	private static boolean isHeader(String line) {
		StringBuilder words = new StringBuilder();

		for (char c : line.toCharArray()) {
			if (Character.isLetter(c)) {
				words.append(Character.toLowerCase(c));
			} else if (Character.isWhitespace(c) || isDecoration(c)) {
				if (!words.isEmpty() && words.charAt(words.length() - 1) != ' ') {
					words.append(' ');
				}
			} else {
				return false;   // digits or punctuation EMC's header does not use
			}
		}

		return words.toString().strip().equals("residence info");
	}

	private static boolean isDecoration(char c) {
		return c == '~' || c == '-' || c == '=' || c == '_' || c == '*' || c == '<' || c == '>';
	}

	/** A label is a short run of letters and spaces — "Derelict Status", never a sentence. */
	private static boolean isLabel(String candidate) {
		if (candidate.isBlank() || candidate.length() > 24) {
			return false;
		}

		for (char c : candidate.toCharArray()) {
			if (!Character.isLetter(c) && c != ' ') {
				return false;
			}
		}

		return true;
	}

	/** EMC writes a bare number; a future comma or "#" prefix should not lose the address. */
	private static Integer digits(String value) {
		StringBuilder number = new StringBuilder();

		for (char c : value.toCharArray()) {
			if (Character.isDigit(c)) {
				number.append(c);
			}
		}

		try {
			return number.isEmpty() ? null : Integer.valueOf(number.toString());
		} catch (NumberFormatException e) {
			return null;        // an address longer than an int is not an address
		}
	}

	private static String emptyToNull(String value) {
		return value.isEmpty() ? null : value;
	}
}
