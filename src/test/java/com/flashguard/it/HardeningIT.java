package com.flashguard.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.ResponseEntity;

/** Regression tests for the stock-overflow and request-body-size hardening, over real HTTP and MySQL. */
class HardeningIT extends IntegrationTestSupport {

    /** Default {@code flashguard.http.max-request-body-size} (16KB). */
    private static final int LIMIT = 16 * 1024;

    private static final HttpClient CLIENT = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private static final ObjectMapper JSON = new ObjectMapper();

    @LocalServerPort
    private int serverPort;

    // --- restock overflow -------------------------------------------------------------------------

    @Test
    void restockUpToTheMaximumSucceedsAndOneMoreUnitIsRejectedWithoutChangingStock() {
        long productId = createProduct(0);
        jdbc.update("UPDATE product SET stock_quantity = ? WHERE id = ?", Integer.MAX_VALUE - 5, productId);

        ResponseEntity<JsonNode> toMax = restock(productId, 5);
        ResponseEntity<JsonNode> overMax = restock(productId, 1);

        assertThat(toMax.getStatusCode().value()).isEqualTo(200);
        assertThat(toMax.getBody().get("stockQuantity").asInt()).isEqualTo(Integer.MAX_VALUE);
        assertThat(overMax.getStatusCode().value()).isEqualTo(409);
        assertThat(overMax.getBody().get("code").asText()).isEqualTo("STOCK_LIMIT_EXCEEDED");
        assertThat(overMax.getBody().get("currentStock").asInt()).isEqualTo(Integer.MAX_VALUE);
        assertThat(overMax.getBody().get("maximumStock").asInt()).isEqualTo(Integer.MAX_VALUE);
        assertThat(stockOf(productId)).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    void largeRestockThatWouldOverflowIsRejectedWithoutChangingStock() {
        long productId = createProduct(0);
        jdbc.update("UPDATE product SET stock_quantity = ? WHERE id = ?", Integer.MAX_VALUE - 999_999, productId);

        ResponseEntity<JsonNode> response = restock(productId, 1_000_000);

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody().get("code").asText()).isEqualTo("STOCK_LIMIT_EXCEEDED");
        assertThat(stockOf(productId)).isEqualTo(Integer.MAX_VALUE - 999_999);
    }

    // --- request-body size limit ------------------------------------------------------------------

    @Test
    void bodiesBelowAndExactlyAtTheLimitAreAccepted() throws Exception {
        long productId = createProduct(10);

        HttpResponse<String> below = post(paddedOrder(productId, "size-below", LIMIT - 1), true);
        HttpResponse<String> atLimit = post(paddedOrder(productId, "size-at", LIMIT), true);

        assertThat(below.statusCode()).isEqualTo(201);
        assertThat(atLimit.statusCode()).isEqualTo(201);
        assertThat(stockOf(productId)).isEqualTo(8);
    }

    @Test
    void declaredBodyOneByteOverTheLimitIsRejectedBeforeParsing() throws Exception {
        long productId = createProduct(10);

        HttpResponse<String> response = post(paddedOrder(productId, "size-over", LIMIT + 1), true);

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/problem+json"));
        JsonNode problem = JSON.readTree(response.body());
        assertThat(problem.get("code").asText()).isEqualTo("PAYLOAD_TOO_LARGE");
        assertThat(problem.get("maxBytes").asLong()).isEqualTo(LIMIT);
        assertThat(stockOf(productId)).isEqualTo(10);
        assertThat(ordersFor(productId)).isZero();
    }

    @Test
    void chunkedBodiesAreCountedWhileReading() throws Exception {
        long productId = createProduct(10);

        HttpResponse<String> small = post(paddedOrder(productId, "chunked-small", 200), false);
        HttpResponse<String> oversized = post(paddedOrder(productId, "chunked-big", 200 * 1024), false);

        assertThat(small.statusCode()).isEqualTo(201);
        assertThat(oversized.statusCode()).isEqualTo(413);
        assertThat(JSON.readTree(oversized.body()).get("code").asText()).isEqualTo("PAYLOAD_TOO_LARGE");
        assertThat(stockOf(productId)).isEqualTo(9);
        assertThat(ordersFor(productId)).isEqualTo(1);
    }

    @Test
    void chunkedBodyWithAnOversizedJsonValueIsRejected() throws Exception {
        long productId = createProduct(10);
        byte[] body = ("{\"productId\":" + productId + ",\"customerId\":\"" + "x".repeat(LIMIT * 4)
                + "\",\"quantity\":1}").getBytes(StandardCharsets.UTF_8);

        HttpResponse<String> response = post(body, false);

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(JSON.readTree(response.body()).get("code").asText()).isEqualTo("PAYLOAD_TOO_LARGE");
        assertThat(stockOf(productId)).isEqualTo(10);
    }

    private ResponseEntity<JsonNode> restock(long productId, int quantity) {
        return http.postForEntity("/api/products/" + productId + "/restock", Map.of("quantity", quantity),
                JsonNode.class);
    }

    /** A valid purchase body padded with trailing whitespace to exactly {@code totalBytes} bytes. */
    private static byte[] paddedOrder(long productId, String customerId, int totalBytes) {
        String json = "{\"productId\":" + productId + ",\"customerId\":\"" + customerId + "\",\"quantity\":1}";
        int padding = totalBytes - json.getBytes(StandardCharsets.UTF_8).length;
        assertThat(padding).as("padding").isNotNegative();
        byte[] body = (json + " ".repeat(padding)).getBytes(StandardCharsets.UTF_8);
        assertThat(body).hasSize(totalBytes);
        return body;
    }

    /** Posts with a declared Content-Length, or (declared = false) as a chunked body of unknown length. */
    private HttpResponse<String> post(byte[] body, boolean declared) throws Exception {
        BodyPublisher publisher = declared
                ? BodyPublishers.ofByteArray(body)
                : BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body));
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + serverPort + "/api/orders"))
                .header("Content-Type", "application/json")
                .POST(publisher)
                .build();
        return CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
