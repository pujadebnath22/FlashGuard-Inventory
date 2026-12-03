package com.flashguard.ordering;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class PurchaseOrderTest {

    private final PurchaseOrder order =
            new PurchaseOrder(3L, "alice", 2, "key-abcdefgh", Instant.parse("2026-01-01T00:00:00Z"));

    @Test
    void matchesOnlyTheSameProductCustomerAndQuantity() {
        assertThat(order.matches(new PurchaseCommand(3L, "alice", 2, "key-abcdefgh"))).isTrue();
        assertThat(order.matches(new PurchaseCommand(4L, "alice", 2, "key-abcdefgh"))).isFalse();
        assertThat(order.matches(new PurchaseCommand(3L, "bob", 2, "key-abcdefgh"))).isFalse();
        assertThat(order.matches(new PurchaseCommand(3L, "alice", 1, "key-abcdefgh"))).isFalse();
    }

    @Test
    void replayReturnsStoredOrderOrRejectsMismatch() {
        assertThat(PurchaseTransaction.replay(order, new PurchaseCommand(3L, "alice", 2, "key-abcdefgh")).replayed())
                .isTrue();
        assertThatThrownBy(() -> PurchaseTransaction.replay(order, new PurchaseCommand(3L, "alice", 5, "key-abcdefgh")))
                .isInstanceOf(IdempotencyKeyReusedException.class);
    }
}
