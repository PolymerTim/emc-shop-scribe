package com.github.polymertim.emcshopscribe.core;

import java.util.List;

/**
 * Outcome of resolving a sign's item text against the catalog
 * (docs/specs/sign-grammar.md section 4). CONFIRMED is applied by the capture
 * layer when a linked container's contents identify the item conclusively.
 */
public record Resolution(Status status, String item, List<String> candidates, String note) {

	public enum Status { EXACT, LEARNED, INFERRED, AMBIGUOUS, UNRESOLVED, CUSTOM, CONFIRMED }

	public static Resolution exact(String item) {
		return new Resolution(Status.EXACT, item, List.of(item), null);
	}

	public static Resolution learned(String item) {
		return new Resolution(Status.LEARNED, item, List.of(item), null);
	}

	public static Resolution inferred(String item, String note) {
		return new Resolution(Status.INFERRED, item, List.of(item), note);
	}

	public static Resolution ambiguous(List<String> candidates, String note) {
		return new Resolution(Status.AMBIGUOUS, null, List.copyOf(candidates), note);
	}

	public static Resolution unresolved(String note) {
		return new Resolution(Status.UNRESOLVED, null, List.of(), note);
	}

	public static Resolution custom() {
		return new Resolution(Status.CUSTOM, null, List.of(), "custom-text sign; item identity not on the sign");
	}

	public static Resolution confirmed(String item) {
		return new Resolution(Status.CONFIRMED, item, List.of(item), "identified from linked container contents");
	}
}
