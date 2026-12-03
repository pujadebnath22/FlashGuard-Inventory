package com.flashguard.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.ResponseEntity;

/** End-to-end behaviour of the public API against MySQL and Redis. */
class PurchaseFlowIT extends IntegrationTestSupport {

    @LocalServerPort
    private int serverPort;

    @Test
    void normalPurchaseDecrementsStockAndRecordsTheOrder() {
        long productId = createProduct(10);

        ResponseEntity<JsonNode> response = purchase(productId, "alice", 3);

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        long orderId = response.getBody().get("id").asLong();
        assertThat(response.getHeaders().getLocation()).hasToString("/api/orders/" + orderId);
        assertThat(stockOf(productId)).isEqualTo(7);
        assertThat(ordersFor(productId)).isEqualTo(1);

        JsonNode order = http.getForObject("/api/orders/" + orderId, JsonNode.class);
        assertThat(order.get("quantity").asInt()).isEqualTo(3);
        assertThat(order.get("customerId").asText()).isEqualTo("alice");

        JsonNode sales = http.getForObject("/api/products/" + productId + "/sales", JsonNode.class);
        assertThat(sales.get("stockQuantity").asInt()).isEqualTo(7);
        assertThat(sales.get("ordersPlaced").asLong()).isEqualTo(1);
        assertThat(sales.get("unitsSold").asLong()).isEqualTo(3);
    }

    @Test
    void insufficientStockIsRejectedAndLeavesNothingBehind() {
        long productId = createProduct(2);

        ResponseEntity<JsonNode> response = purchase(productId, "bob", 3);

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody().get("code").asText()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(response.getBody().get("available").asInt()).isEqualTo(2);
        assertThat(stockOf(productId)).isEqualTo(2);
        assertThat(ordersFor(productId)).isZero();
    }

    @Test
    void soldOutProductReportsUnavailableUntilRestocked() {
        long productId = createProduct(1);
        assertThat(purchase(productId, "carol", 1).getStatusCode().value()).isEqualTo(201);
        assertThat(http.getForObject("/api/products/" + productId, JsonNode.class).get("available").asBoolean())
                .isFalse();
        assertThat(purchase(productId, "dave", 1).getStatusCode().value()).isEqualTo(409);

        ResponseEntity<JsonNode> restocked = http.postForEntity("/api/products/" + productId + "/restock",
                Map.of("quantity", 4), JsonNode.class);

        assertThat(restocked.getStatusCode().value()).isEqualTo(200);
        assertThat(restocked.getBody().get("stockQuantity").asInt()).isEqualTo(4);
        assertThat(purchase(productId, "dave", 1).getStatusCode().value()).isEqualTo(201);
        assertThat(stockOf(productId)).isEqualTo(3);
    }

    @Test
    void inactiveProductCannotBeBought() {
        long productId = createProduct(5, "INACTIVE");

        ResponseEntity<JsonNode> response = purchase(productId, "erin", 1);

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody().get("code").asText()).isEqualTo("PRODUCT_UNAVAILABLE");
        assertThat(stockOf(productId)).isEqualTo(5);
    }

    @Test
    void missingProductReturns404() {
        ResponseEntity<JsonNode> response = purchase(Long.MAX_VALUE, "frank", 1);

        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(response.getBody().get("code").asText()).isEqualTo("PRODUCT_NOT_FOUND");
    }

    @Test
    void invalidQuantitiesAreRejectedWithoutTouchingStock() {
        long productId = createProduct(50);

        ResponseEntity<JsonNode> zero = purchase(productId, "gina", 0);
        ResponseEntity<JsonNode> overLimit = purchase(productId, "gina", 6);

        assertThat(zero.getStatusCode().value()).isEqualTo(400);
        assertThat(zero.getBody().get("code").asText()).isEqualTo("VALIDATION_FAILED");
        assertThat(overLimit.getStatusCode().value()).isEqualTo(400);
        assertThat(overLimit.getBody().get("code").asText()).isEqualTo("QUANTITY_LIMIT_EXCEEDED");
        assertThat(overLimit.getBody().get("maxQuantityPerOrder").asInt()).isEqualTo(5);
        assertThat(stockOf(productId)).isEqualTo(50);
    }

    @Test
    void duplicateSkuIsRejected() {
        Map<String, Object> body = Map.of("sku", "DUPLICATE-SKU-" + System.nanoTime(), "name", "x", "initialStock", 1);
        assertThat(http.postForEntity("/api/products", body, JsonNode.class).getStatusCode().value()).isEqualTo(201);

        ResponseEntity<JsonNode> again = http.postForEntity("/api/products", body, JsonNode.class);

        assertThat(again.getStatusCode().value()).isEqualTo(409);
        assertThat(again.getBody().get("code").asText()).isEqualTo("DUPLICATE_SKU");
    }

    @Test
    void operationalEndpointsAreServedOnTheManagementPort() {
        assertThat(managementPort).isNotEqualTo(serverPort);
        assertThat(http.getForEntity(management("/actuator/health/readiness"), String.class).getStatusCode().value())
                .isEqualTo(200);
        assertThat(http.getForObject(management("/actuator/health"), JsonNode.class)
                .at("/components/redis/status").asText()).isEqualTo("UP");
        assertThat(http.getForObject(management("/actuator/info"), JsonNode.class).at("/build/name").asText())
                .isEqualTo("FlashGuard Inventory");
        assertThat(http.getForObject(management("/actuator/prometheus"), String.class))
                .contains("flashguard_purchases_total")
                .contains("flashguard_lock_acquire_seconds");
    }

    @Test
    void apiPortServesNoManagementEndpoints() {
        for (String path : List.of("/actuator", "/actuator/health", "/actuator/info", "/actuator/prometheus",
                "/actuator/env", "/actuator/heapdump")) {
            assertThat(http.getForEntity(path, String.class).getStatusCode().value()).as(path).isEqualTo(404);
        }
    }

    @Test
    void sensitiveActuatorEndpointsAreNotExposedEvenOnTheManagementPort() {
        for (String path : List.of("/actuator/env", "/actuator/beans", "/actuator/configprops", "/actuator/heapdump",
                "/actuator/threaddump", "/actuator/loggers", "/actuator/mappings", "/actuator/metrics",
                "/actuator/shutdown")) {
            assertThat(http.getForEntity(management(path), String.class).getStatusCode().value()).as(path)
                    .isEqualTo(404);
        }
        assertThat(http.getForObject(management("/actuator/health"), String.class)).doesNotContain("\"details\"");
    }

}
