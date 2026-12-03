package com.flashguard.ordering.api;

import com.flashguard.ordering.PurchaseOrder;
import java.time.Instant;

public record OrderView(Long id, Long productId, String customerId, int quantity, Instant createdAt) {

    public static OrderView of(PurchaseOrder order) {
        return new OrderView(order.getId(), order.getProductId(), order.getCustomerId(), order.getQuantity(),
                order.getCreatedAt());
    }
}
