package com.flashguard.locking;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code flashguard.lock.*}. The lease is explicit (no watchdog renewal): if a transaction outlives
 * it, the lock expires and the optimistic version check remains the safety net.
 */
@ConfigurationProperties("flashguard.lock")
public record LockSettings(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("1500ms") Duration waitTime,
        @DefaultValue("10s") Duration leaseTime,
        @DefaultValue("PROCEED") RedisFailureMode redisFailureMode,
        @DefaultValue("1s") Duration retryAfter) {

    public LockSettings {
        if (waitTime.isNegative()) {
            throw new IllegalArgumentException("flashguard.lock.wait-time must not be negative");
        }
        if (leaseTime.isZero() || leaseTime.isNegative()) {
            throw new IllegalArgumentException("flashguard.lock.lease-time must be positive");
        }
        if (retryAfter.isZero() || retryAfter.isNegative()) {
            throw new IllegalArgumentException("flashguard.lock.retry-after must be positive");
        }
    }
}
