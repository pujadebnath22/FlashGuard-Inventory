package com.flashguard.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;

/**
 * The same race with the distributed lock switched off: correctness must come from the database
 * transaction and the {@code @Version} check alone. More buyers may receive a conflict, but stock
 * must never go negative and every sold unit must have exactly one order.
 */
@TestPropertySource(properties = "flashguard.lock.enabled=false")
class OptimisticOnlyConcurrencyIT extends IntegrationTestSupport {

    @Autowired
    private ApplicationContext context;

    @Test
    void noRedisLockIsConfigured() {
        assertThat(context.getBeanProvider(RedissonClient.class).getIfAvailable()).isNull();
    }

    @Test
    void optimisticLockingAlonePreventsOverselling() throws Exception {
        int stock = 15;
        long productId = createProduct(stock);

        List<ResponseEntity<JsonNode>> responses = runConcurrently(48, i -> purchase(productId, "opt-" + i, 1));

        long created = responses.stream().filter(r -> r.getStatusCode().value() == 201).count();
        int finalStock = stockOf(productId);
        assertThat(responses).allSatisfy(r -> assertThat(r.getStatusCode().value()).isIn(201, 409));
        assertThat(responses.stream().filter(r -> r.getStatusCode().value() == 409))
                .allSatisfy(r -> assertThat(r.getBody().get("code").asText())
                        .isIn("INSUFFICIENT_STOCK", "CONCURRENT_PURCHASE_CONFLICT"));
        assertThat(finalStock).isGreaterThanOrEqualTo(0);
        assertThat(created).isPositive().isEqualTo(stock - finalStock);
        assertThat(ordersFor(productId)).isEqualTo(created);
    }
}
