package com.github.polymertim.emcshopscribe.core;

/**
 * One styled run of text within a sign line, as reported by the capture layer
 * (color is the game's color name, e.g. "green", "red", or null for default).
 */
public record StyledRun(String text, String color) {
}
