package com.flashguard.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class IdempotencyIT extends IntegrationTestSupport {

    @Test
    void repeatingAKeyReturnsTheSameOrderAndChargesStockOnce() {
        long productId = createProduct(10);
        String key = newKey();

        ResponseEntity<JsonNode> first = purchase(productId, "alice", 2, key);
        ResponseEntity<JsonNode> second = purchase(productId, "alice", 2, key);

        assertThat(first.getStatusCode().value()).isEqualTo(201);
        assertThat(second.getStatusCode().value()).isEqualTo(200);
        assertThat(second.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(second.getBody().get("id").asLong()).isEqualTo(first.getBody().get("id").asLong());
        assertThat(stockOf(productId)).isEqualTo(8);
        assertThat(ordersFor(productId)).isEqualTo(1);
    }

    @Test
    void reusingAKeyForADifferentRequestIsRejected() {
        long productId = createProduct(10);
        String key = newKey();
        assertThat(purchase(productId, "alice", 1, key).getStatusCode().value()).isEqualTo(201);

        ResponseEntity<JsonNode> different = purchase(productId, "alice", 2, key);

        assertThat(different.getStatusCode().value()).isEqualTo(409);
        assertThat(different.getBody().get("code").asText()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(stockOf(productId)).isEqualTo(9);
    }

    @Test
    void concurrentRetriesWithOneKeyCreateExactlyOneOrder() throws Exception {
        long productId = createProduct(10);
        String key = newKey();

        List<ResponseEntity<JsonNode>> responses = runConcurrently(12, i -> purchase(productId, "alice", 1, key));

        assertThat(responses).allSatisfy(r -> assertThat(r.getStatusCode().is2xxSuccessful()).isTrue());
        assertThat(responses.stream().filter(r -> r.getStatusCode().value() == 201)).hasSize(1);
        assertThat(responses.stream().map(r -> r.getBody().get("id").asLong()).distinct()).hasSize(1);
        assertThat(ordersFor(productId)).isEqualTo(1);
        assertThat(stockOf(productId)).isEqualTo(9);
    }

    @Test
    void malformedKeyIsRejected() {
        long productId = createProduct(1);

        ResponseEntity<JsonNode> response = purchase(productId, "alice", 1, "no spaces allowed");

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(stockOf(productId)).isEqualTo(1);
    }

    @Test
    void differentCustomersMayUseTheSameKeyIndependently() {
        long productId = createProduct(10);
        String key = newKey();

        ResponseEntity<JsonNode> alice = purchase(productId, "alice", 1, key);
        ResponseEntity<JsonNode> bob = purchase(productId, "bob", 2, key);

        assertThat(alice.getStatusCode().value()).isEqualTo(201);
        assertThat(bob.getStatusCode().value()).isEqualTo(201);
        assertThat(bob.getBody().get("id").asLong()).isNotEqualTo(alice.getBody().get("id").asLong());
        assertThat(stockOf(productId)).isEqualTo(7);
        assertThat(ordersFor(productId)).isEqualTo(2);
    }

    @Test
    void concurrentRequestsFromDifferentCustomersWithOneKeyAreAllProcessed() throws Exception {
        long productId = createProduct(20);
        String key = newKey();

        List<ResponseEntity<JsonNode>> responses = runConcurrently(8, i -> purchase(productId, "cust-" + i, 1, key));

        assertThat(responses).allSatisfy(r -> assertThat(r.getStatusCode().value()).isEqualTo(201));
        assertThat(responses.stream().map(r -> r.getBody().get("id").asLong()).distinct()).hasSize(8);
        assertThat(ordersFor(productId)).isEqualTo(8);
        assertThat(stockOf(productId)).isEqualTo(12);
    }

    @Test
    void aFailedRequestIsNotRecordedSoRetryingTheSameKeyRunsItAgain() {
        long productId = createProduct(1);
        assertThat(purchase(productId, "early-bird", 1).getStatusCode().value()).isEqualTo(201);
        String key = newKey();

        ResponseEntity<JsonNode> soldOut = purchase(productId, "carol", 1, key);
        http.postForEntity("/api/products/" + productId + "/restock", Map.of("quantity", 1), JsonNode.class);
        ResponseEntity<JsonNode> retried = purchase(productId, "carol", 1, key);

        assertThat(soldOut.getStatusCode().value()).isEqualTo(409);
        assertThat(soldOut.getBody().get("code").asText()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(retried.getStatusCode().value()).as("failures are not stored, so the retry executes").isEqualTo(201);
        assertThat(retried.getHeaders().getFirst("Idempotent-Replayed")).isNull();
        assertThat(stockOf(productId)).isZero();
        assertThat(ordersFor(productId)).isEqualTo(2);
    }

    private static String newKey() {
        return "it-" + UUID.randomUUID();
    }
}
