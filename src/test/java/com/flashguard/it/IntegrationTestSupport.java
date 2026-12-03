package com.flashguard.it;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.utility.DockerImageName;

/**
 * Base class for integration tests: one MySQL and one Redis container shared by every test class
 * (started once, removed by Testcontainers when the JVM exits), the full application on a random
 * port, and helpers that talk to it over real HTTP.
 *
 * <p>Tests never clean tables; each creates its own uniquely named products and only asserts on
 * those, so classes can share the database and Spring's cached context safely.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
// Spring Boot tests disable metric exporters by default; enable them so the prometheus endpoint exists.
@AutoConfigureObservability(tracing = false)
public abstract class IntegrationTestSupport {

    protected static final MySQLContainer<?> MYSQL =
            new MySQLContainer<>(DockerImageName.parse("mysql:8.4")).withDatabaseName("flashguard");

    protected static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine")).withExposedPorts(6379);

    static {
        Startables.deepStart(MYSQL, REDIS).join();
    }

    @DynamicPropertySource
    static void connectToContainers(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        // The first connection through Docker port forwarding can be slow on CI and nested Docker.
        registry.add("spring.datasource.hikari.connection-timeout", () -> "30000");
        registry.add("flashguard.redis.address", () -> "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379));
        // Long enough that a burst of 64 serialized buyers never times out on the lock in CI.
        registry.add("flashguard.lock.wait-time", () -> "8s");
        registry.add("flashguard.purchase.backoff-initial", () -> "2ms");
        registry.add("flashguard.purchase.backoff-max", () -> "20ms");
    }

    @Autowired
    protected TestRestTemplate http;

    @Autowired
    protected JdbcTemplate jdbc;

    /** Actuator runs on a separate management port (randomised in tests, 8081 by default). */
    @LocalManagementPort
    protected int managementPort;

    protected String management(String path) {
        return "http://localhost:" + managementPort + path;
    }

    protected long createProduct(int stock) {
        return createProduct(stock, "ACTIVE");
    }

    protected long createProduct(int stock, String status) {
        String sku = "IT-" + UUID.randomUUID().toString().substring(0, 18);
        ResponseEntity<JsonNode> response = http.postForEntity("/api/products",
                Map.of("sku", sku, "name", "Integration item", "initialStock", stock, "status", status),
                JsonNode.class);
        if (response.getStatusCode().value() != 201) {
            throw new IllegalStateException("could not create product: " + response);
        }
        return response.getBody().get("id").asLong();
    }

    protected ResponseEntity<JsonNode> purchase(long productId, String customerId, int quantity) {
        return purchase(productId, customerId, quantity, null);
    }

    protected ResponseEntity<JsonNode> purchase(long productId, String customerId, int quantity, String idempotencyKey) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        Map<String, Object> body = Map.of("productId", productId, "customerId", customerId, "quantity", quantity);
        return http.postForEntity("/api/orders", new HttpEntity<>(body, headers), JsonNode.class);
    }

    /** Stock as persisted in MySQL, read with plain JDBC (not through the application). */
    protected int stockOf(long productId) {
        return jdbc.queryForObject("SELECT stock_quantity FROM product WHERE id = ?", Integer.class, productId);
    }

    protected long ordersFor(long productId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM purchase_order WHERE product_id = ?", Long.class, productId);
    }

    protected long unitsSold(long productId) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(quantity), 0) FROM purchase_order WHERE product_id = ?",
                Long.class, productId);
    }

    /** Runs {@code count} tasks that all start at the same instant and returns their results in order. */
    protected static <T> List<T> runConcurrently(int count, IntFunction<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return task.apply(index);
                }));
            }
            ready.await(30, TimeUnit.SECONDS);
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(120, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
