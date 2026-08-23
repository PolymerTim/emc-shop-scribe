package com.github.polymertim.emcshopscribe.core;

import java.util.List;

/**
 * The parser's view of one sign: plain text per line (text components flattened,
 * formatting codes stripped) plus, when available, the styled runs of each front
 * line — styling only raises confidence (spec section 3.4), so {@code frontRuns}
 * may be null for capture paths without style information.
 */
public record SignInput(List<String> front, List<List<StyledRun>> frontRuns, List<String> back) {

	/** Convenience for tests and style-less captures: four front lines, blank back. */
	public static SignInput ofFront(String l1, String l2, String l3, String l4) {
		return new SignInput(List.of(l1, l2, l3, l4), null, List.of("", "", "", ""));
	}
}
