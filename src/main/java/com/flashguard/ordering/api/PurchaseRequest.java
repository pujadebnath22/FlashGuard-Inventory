package com.flashguard.ordering.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/orders}. The {@code @Max} here is a hard upper bound; the configurable
 * per-order limit ({@code flashguard.purchase.max-quantity-per-order}) is checked by the service.
 */
public record PurchaseRequest(
        @NotNull @Positive Long productId,
        @NotBlank @Size(max = 64)
        @Pattern(regexp = "[A-Za-z0-9._@-]+", message = "must contain only letters, digits and . _ @ -")
        String customerId,
        @NotNull @Positive @Max(1000) Integer quantity) {
}
