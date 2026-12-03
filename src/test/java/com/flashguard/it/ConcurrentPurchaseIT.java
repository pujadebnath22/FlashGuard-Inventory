package com.flashguard.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;

/** Many buyers racing for limited stock, with the Redis lock enabled (the default configuration). */
class ConcurrentPurchaseIT extends IntegrationTestSupport {

    @Autowired
    private RedissonClient redisson;

    @Test
    void exactlyTheAvailableUnitsAreSold() throws Exception {
        int stock = 20;
        long productId = createProduct(stock);

        List<ResponseEntity<JsonNode>> responses = runConcurrently(64, i -> purchase(productId, "buyer-" + i, 1));

        long created = responses.stream().filter(r -> r.getStatusCode().value() == 201).count();
        assertThat(responses).allSatisfy(r -> assertThat(r.getStatusCode().value()).isIn(201, 409));
        assertThat(responses.stream().filter(r -> r.getStatusCode().value() == 409))
                .allSatisfy(r -> assertThat(r.getBody().get("code").asText()).isEqualTo("INSUFFICIENT_STOCK"));
        assertThat(created).isEqualTo(stock);
        assertThat(stockOf(productId)).isZero();
        assertThat(ordersFor(productId)).isEqualTo(stock);
        assertThat(unitsSold(productId)).isEqualTo(stock);
        assertThat(redisson.getLock("flashguard:lock:product:" + productId).isLocked())
                .as("every request released its lock").isFalse();
    }

    @Test
    void mixedQuantitiesNeverOversell() throws Exception {
        int stock = 30;
        long productId = createProduct(stock);

        List<ResponseEntity<JsonNode>> responses =
                runConcurrently(40, i -> purchase(productId, "mixed-" + i, (i % 3) + 1));

        long unitsInSuccessfulResponses = responses.stream()
                .filter(r -> r.getStatusCode().value() == 201)
                .mapToLong(r -> r.getBody().get("quantity").asLong())
                .sum();
        int finalStock = stockOf(productId);
        assertThat(responses).allSatisfy(r -> assertThat(r.getStatusCode().value()).isIn(201, 409));
        assertThat(finalStock).isBetween(0, stock);
        assertThat(unitsSold(productId)).isEqualTo(stock - finalStock).isEqualTo(unitsInSuccessfulResponses);
        // Demand (80 units) far exceeds supply, so at most 2 units can be left over (a 3-unit request).
        assertThat(finalStock).isLessThanOrEqualTo(2);
    }
}
