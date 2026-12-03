package com.flashguard.ordering;

/** Aggregate of all orders for one product. */
public record SalesTotals(long orders, long units) {
}
