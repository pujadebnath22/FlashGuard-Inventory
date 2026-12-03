package com.flashguard.ordering;

/** A validated purchase request. {@code idempotencyKey} is null when the client did not send one. */
public record PurchaseCommand(long productId, String customerId, int quantity, String idempotencyKey) {
}
