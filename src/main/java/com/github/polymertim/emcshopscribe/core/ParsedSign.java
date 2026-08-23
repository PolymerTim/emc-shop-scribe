package com.github.polymertim.emcshopscribe.core;

import java.util.List;

/**
 * Result of parsing one sign's front face (docs/specs/sign-grammar.md section 2).
 * Item resolution is a separate stage ({@link NameResolver}); {@code itemText} is
 * line 4 verbatim (normalized whitespace) for SHOP and CHOOSE kinds.
 */
public record ParsedSign(Kind kind, String owner, Integer lotQty, Price buy, Price sell,
		String itemText, List<String> notes) {

	public enum Kind { SHOP, PENDING, CHOOSE, NOT_SHOP }
}
