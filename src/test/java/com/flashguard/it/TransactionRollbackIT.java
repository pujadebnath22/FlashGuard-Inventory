package com.flashguard.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import com.fasterxml.jackson.databind.JsonNode;
import com.flashguard.ordering.PurchaseOrder;
import com.flashguard.ordering.PurchaseOrderRepository;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** A failure after the stock UPDATE has already executed must leave no trace. */
class TransactionRollbackIT extends IntegrationTestSupport {

    @MockitoSpyBean
    private PurchaseOrderRepository orders;

    @Autowired
    private RedissonClient redisson;

    @Test
    void failureWhileWritingTheOrderRollsBackTheStockDecrement() {
        long productId = createProduct(5);
        // The product UPDATE is flushed before the order insert, so this fails mid-transaction.
        doThrow(new DataAccessResourceFailureException("simulated database failure"))
                .when(orders).saveAndFlush(any(PurchaseOrder.class));

        ResponseEntity<JsonNode> response = purchase(productId, "rollback", 2);

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody().get("code").asText()).isEqualTo("INTERNAL_ERROR");
        assertThat(response.getBody().toString()).doesNotContain("simulated");
        assertThat(stockOf(productId)).isEqualTo(5);
        assertThat(ordersFor(productId)).isZero();
        assertThat(redisson.getLock("flashguard:lock:product:" + productId).isLocked()).isFalse();
    }
}
