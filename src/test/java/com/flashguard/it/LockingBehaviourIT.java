package com.flashguard.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.flashguard.catalog.Product;
import com.flashguard.catalog.ProductRepository;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

class LockingBehaviourIT extends IntegrationTestSupport {

    @Autowired
    private RedissonClient redisson;

    @Autowired
    private ProductRepository products;

    @Test
    void lockHeldByAnotherOwnerMakesBuyersRetryAndIsNotReleasedByThem() {
        long productId = createProduct(5);
        RLock foreign = redisson.getLock("flashguard:lock:product:" + productId);
        foreign.lock(60, TimeUnit.SECONDS);
        try {
            ResponseEntity<JsonNode> response = purchase(productId, "waiter", 1);

            assertThat(response.getStatusCode().value()).isEqualTo(503);
            assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("1");
            assertThat(response.getBody().get("code").asText()).isEqualTo("INVENTORY_BUSY");
            assertThat(stockOf(productId)).isEqualTo(5);
            assertThat(ordersFor(productId)).isZero();
            assertThat(foreign.isHeldByCurrentThread()).as("the foreign owner still holds its lock").isTrue();
        } finally {
            foreign.unlock();
        }
        assertThat(purchase(productId, "waiter", 1).getStatusCode().value()).isEqualTo(201);
    }

    @Test
    void staleWriteIsRejectedByTheVersionCheck() {
        long productId = createProduct(10);
        Product stale = products.findById(productId).orElseThrow(); // detached copy at version 0

        assertThat(purchase(productId, "fresh", 1).getStatusCode().value()).isEqualTo(201); // bumps the version
        stale.restock(100, Instant.now());

        assertThatThrownBy(() -> products.saveAndFlush(stale))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        assertThat(stockOf(productId)).isEqualTo(9);
    }
}
