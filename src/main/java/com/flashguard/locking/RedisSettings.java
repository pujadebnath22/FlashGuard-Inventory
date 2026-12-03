package com.flashguard.locking;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * {@code flashguard.redis.*}: connection settings for the Redisson client. Set them through
 * environment variables such as {@code FLASHGUARD_REDIS_ADDRESS} and {@code FLASHGUARD_REDIS_PASSWORD}.
 */
@Validated
@ConfigurationProperties("flashguard.redis")
public record RedisSettings(
        @DefaultValue("redis://localhost:6379")
        @NotBlank
        @Pattern(regexp = "rediss?://[^\\s/]+:\\d{1,5}", message = "must look like redis://host:port or rediss://host:port")
        String address,
        String username,
        String password,
        @DefaultValue("0") @Min(0) @Max(15) int database,
        @DefaultValue("1s") Duration timeout,
        @DefaultValue("2s") Duration connectTimeout,
        @DefaultValue("1") @Min(0) @Max(10) int retryAttempts,
        @DefaultValue("200ms") Duration retryInterval,
        @DefaultValue("32") @Min(1) int connectionPoolSize,
        @DefaultValue("4") @Min(0) int connectionMinimumIdleSize) {

    public RedisSettings {
        if (timeout.isZero() || timeout.isNegative() || connectTimeout.isZero() || connectTimeout.isNegative()) {
            throw new IllegalArgumentException("flashguard.redis timeouts must be positive");
        }
        if (retryInterval.isNegative()) {
            throw new IllegalArgumentException("flashguard.redis.retry-interval must not be negative");
        }
        if (connectionMinimumIdleSize > connectionPoolSize) {
            throw new IllegalArgumentException(
                    "flashguard.redis.connection-minimum-idle-size must not exceed connection-pool-size");
        }
    }
}
