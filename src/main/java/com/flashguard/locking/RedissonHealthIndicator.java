package com.flashguard.locking;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.redisson.api.RedissonClient;
import org.redisson.api.redisnode.RedisNodes;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;

/**
 * Reports Redis reachability as the {@code redis} health component. It is deliberately not part of
 * the readiness group: with the default PROCEED failure mode the service still sells correctly
 * without Redis, so a Redis outage must not take instances out of rotation.
 */
public class RedissonHealthIndicator implements HealthIndicator {

    private final RedissonClient redisson;
    private final Duration timeout;

    public RedissonHealthIndicator(RedissonClient redisson, Duration timeout) {
        this.redisson = redisson;
        this.timeout = timeout;
    }

    @Override
    public Health health() {
        try {
            boolean reachable = redisson.getRedisNodes(RedisNodes.SINGLE).pingAll(timeout.toMillis(),
                    TimeUnit.MILLISECONDS);
            return reachable ? Health.up().build() : Health.down().withDetail("reason", "ping failed").build();
        } catch (RuntimeException failure) {
            return Health.down(failure).build();
        }
    }
}
