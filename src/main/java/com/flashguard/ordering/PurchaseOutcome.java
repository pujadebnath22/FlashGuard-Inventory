package com.flashguard.ordering;

import com.flashguard.ordering.api.OrderView;

/** The order produced by a purchase; {@code replayed} is true for a repeated idempotency key. */
public record PurchaseOutcome(OrderView order, boolean replayed) {
}
