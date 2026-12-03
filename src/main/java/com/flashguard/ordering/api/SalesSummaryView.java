package com.flashguard.ordering.api;

/** Stock and order totals for one product; useful for checking the no-oversell invariant. */
public record SalesSummaryView(long productId, int stockQuantity, long ordersPlaced, long unitsSold) {
}
