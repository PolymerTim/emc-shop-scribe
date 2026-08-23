package com.github.polymertim.emcshopscribe.core;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The sidecar (docs/specs/capture-and-export.md §6.2) — an errand list, written for the owner. */
class UnresolvedReportTest {

	private static final Instant NOW = Instant.parse("2026-07-26T12:00:00Z");

	@Test
	@DisplayName("each left-out shop says what it read, why it was left out, and where to go")
	void listsEachShop() {
		String report = UnresolvedReport.render(result(List.of(new ShopExport.Unresolved("Splash Potion",
				"the sign text could name several items", "sign at 2,-60,1, container at 2,-60,0", NOW)),
				List.of()), NOW);

		assertTrue(report.contains("Splash Potion"), report);
		assertTrue(report.contains("could name several items"), report);
		assertTrue(report.contains("2,-60,0"), report);
		// The fix is an errand, so the file says what the errand is.
		assertTrue(report.contains("/scribe on"), report);
	}

	@Test
	@DisplayName("nothing left out says so, rather than leaving an empty file to puzzle over")
	void saysWhenThereIsNothingToFix() {
		String report = UnresolvedReport.render(result(List.of(), List.of()), NOW);

		assertTrue(report.contains("Nothing to fix"), report);
	}

	@Test
	@DisplayName("judgement calls the export had to make are written down too")
	void carriesTheWarnings() {
		String report = UnresolvedReport.render(
				result(List.of(), List.of("Stone is sold at more than one price")), NOW);

		assertTrue(report.contains("Stone is sold at more than one price"), report);
	}

	private static ShopExport.Result result(List<ShopExport.Unresolved> unresolved, List<String> warnings) {
		return new ShopExport.Result(List.of(), unresolved,
				new ShopExport.Summary(0, 0, 0, 0, 0, unresolved.size(), warnings));
	}
}
