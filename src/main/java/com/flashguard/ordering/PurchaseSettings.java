package com.flashguard.ordering;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** {@code flashguard.purchase.*}: per-order limit and optimistic-conflict retry policy. */
@Validated
@ConfigurationProperties("flashguard.purchase")
public record PurchaseSettings(
        @DefaultValue("5") @Min(1) @Max(1000) int maxQuantityPerOrder,
        @DefaultValue("4") @Min(1) @Max(20) int maxAttempts,
        @DefaultValue("10ms") Duration backoffInitial,
        @DefaultValue("100ms") Duration backoffMax) {

    public PurchaseSettings {
        if (backoffInitial.isNegative() || backoffMax.isNegative()) {
            throw new IllegalArgumentException("flashguard.purchase backoff durations must not be negative");
        }
        if (backoffMax.compareTo(backoffInitial) < 0) {
            throw new IllegalArgumentException("flashguard.purchase.backoff-max must be >= backoff-initial");
        }
    }
}
