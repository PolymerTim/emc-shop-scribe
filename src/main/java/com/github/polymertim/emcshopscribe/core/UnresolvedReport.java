package com.github.polymertim.emcshopscribe.core;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * The sidecar that goes with the inventory CSV (docs/specs/capture-and-export.md §6.2): the shops
 * that were captured but left out, and what to do about each one.
 *
 * <p>It exists because the alternative to saying so is a quietly shorter file. A shop whose item
 * name could not be worked out is not a failure to hide — it is a five-second errand: open that
 * container while recording, and the container identifies its own contents (CONFIRMED) and teaches
 * the dictionary, so the next export has the row. Written for the owner to read, not for a program
 * to parse.
 */
public final class UnresolvedReport {

	private static final DateTimeFormatter TIMESTAMP =
			DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss'Z'").withZone(ZoneOffset.UTC);

	private UnresolvedReport() {
	}

	public static String render(ShopExport.Result result, Instant writtenAt) {
		StringBuilder out = new StringBuilder();

		out.append("EMC Shop Scribe — shops left out of the inventory export\n");
		out.append("Written ").append(TIMESTAMP.format(writtenAt)).append("\n\n");

		if (result.unresolved().isEmpty()) {
			out.append("Nothing to fix: every shop this export covered made it into the CSV.\n");
		} else {
			out.append("These ").append(result.unresolved().size())
					.append(" shop sign(s) were captured, but the item they sell could not be identified,\n");
			out.append("so they are not in the inventory CSV. To fix one: run /scribe on and open that\n");
			out.append("container — the mod reads the item from what is inside, and remembers it.\n\n");

			for (ShopExport.Unresolved shop : result.unresolved()) {
				out.append("- \"").append(shop.signText() == null ? "" : shop.signText()).append("\"\n");
				out.append("    why:      ").append(shop.reason()).append("\n");
				out.append("    where:    ").append(shop.where()).append("\n");
				out.append("    captured: ")
						.append(shop.when() == null ? "unknown" : TIMESTAMP.format(shop.when())).append("\n\n");
			}
		}

		if (!result.summary().warnings().isEmpty()) {
			out.append("\nAlso worth a look — the export had to make a judgement call here:\n\n");

			for (String warning : result.summary().warnings()) {
				out.append("- ").append(warning).append("\n");
			}
		}

		return out.toString();
	}
}
