package com.github.polymertim.emcshopscribe.core;

/** A buy or sell price: either FREE or a whole-rupee amount. */
public record Price(long amount, boolean free) {

	public static final Price FREE_PRICE = new Price(0, true);

	public static Price of(long amount) {
		return new Price(amount, false);
	}
}
