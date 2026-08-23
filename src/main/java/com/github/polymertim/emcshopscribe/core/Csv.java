package com.github.polymertim.emcshopscribe.core;

import java.util.List;

/**
 * The comma-separated-values rules, in one place: quoting, escaping and line endings.
 *
 * <p>Both exports (docs/specs/capture-and-export.md §6) write through here, and the one that matters
 * — the EMC Shopkeeper inventory CSV — is read back by another program, so the format is a contract
 * rather than a convenience. What that contract needs is ordinary RFC-4180: a cell is quoted only
 * when it has to be, a quote inside a quoted cell is doubled, and rows end with a bare newline.
 *
 * <p>Two deliberate choices, both for the round trip: <b>no BOM and no separator other than a
 * comma</b> (Shopkeeper tolerates a BOM, semicolons and tabs on import, but a file we write should
 * be the plain case), and <b>quoting only where needed</b>, so a hand-inspected file reads as the
 * numbers and names it holds instead of as a wall of quotation marks.
 */
public final class Csv {

	private Csv() {
	}

	/** Appends one row, quoted as needed, terminated by a newline. */
	public static void appendRow(StringBuilder out, List<String> cells) {
		for (int i = 0; i < cells.size(); i++) {
			if (i > 0) {
				out.append(',');
			}

			out.append(cell(cells.get(i)));
		}

		out.append('\n');
	}

	/** {@return one cell, quoted if its content would otherwise change the file's shape} */
	public static String cell(String value) {
		if (value == null || value.isEmpty()) {
			return "";
		}

		boolean needsQuotes = value.indexOf(',') >= 0 || value.indexOf('"') >= 0
				|| value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0
				|| value.startsWith(" ") || value.endsWith(" ");

		return needsQuotes ? '"' + value.replace("\"", "\"\"") + '"' : value;
	}
}
