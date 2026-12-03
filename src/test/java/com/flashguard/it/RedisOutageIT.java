package com.flashguard.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.dockerjava.api.DockerClient;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.testcontainers.DockerClientFactory;

/**
 * Pauses the Redis container mid-sale. In the default PROCEED mode purchases must keep working
 * (optimistic locking only), never return 5xx and never oversell; once Redis is back, purchases must
 * be coordinated by the lock again.
 */
class RedisOutageIT extends IntegrationTestSupport {

    @Autowired
    private MeterRegistry meters;

    @Test
    void purchasesStayCorrectDuringAnOutageAndLockingResumesAfterwards() throws Exception {
        long productId = createProduct(10);
        double degradedBefore = acquisitions("redis_unavailable");

        DockerClient docker = DockerClientFactory.instance().client();
        docker.pauseContainerCmd(REDIS.getContainerId()).exec();
        List<ResponseEntity<JsonNode>> responses;
        try {
            responses = runConcurrently(12, i -> purchase(productId, "outage-" + i, 1));
        } finally {
            docker.unpauseContainerCmd(REDIS.getContainerId()).exec();
        }

        long created = responses.stream().filter(r -> r.getStatusCode().value() == 201).count();
        assertThat(responses).allSatisfy(r -> assertThat(r.getStatusCode().value()).isIn(201, 409));
        assertThat(created).isPositive();
        assertThat(stockOf(productId)).isGreaterThanOrEqualTo(0).isEqualTo(10 - (int) created);
        assertThat(ordersFor(productId)).isEqualTo(created);
        assertThat(acquisitions("redis_unavailable")).isGreaterThan(degradedBefore);

        // Recovery: within a bounded time, purchases are coordinated by the Redis lock again.
        long recoveryProduct = createProduct(100);
        double acquiredBefore = acquisitions("acquired");
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (acquisitions("acquired") <= acquiredBefore && Instant.now().isBefore(deadline)) {
            assertThat(purchase(recoveryProduct, "recovery", 1).getStatusCode().value()).isEqualTo(201);
            Thread.sleep(200);
        }
        assertThat(acquisitions("acquired")).as("lock acquired again after Redis recovered")
                .isGreaterThan(acquiredBefore);
        assertThat(http.getForObject(management("/actuator/health"), JsonNode.class).at("/components/redis/status").asText())
                .isEqualTo("UP");
    }

    private double acquisitions(String outcome) {
        return meters.get("flashguard.lock.acquire").tag("outcome", outcome).timer().count();
    }
}
