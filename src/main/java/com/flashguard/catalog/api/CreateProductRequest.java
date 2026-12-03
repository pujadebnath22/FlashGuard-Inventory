package com.flashguard.catalog.api;

import com.flashguard.catalog.ProductStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** Body of {@code POST /api/products}. {@code status} is optional and defaults to ACTIVE. */
public record CreateProductRequest(
        @NotBlank @Size(max = 64)
        @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_-]*", message = "must contain only letters, digits, hyphens or underscores")
        String sku,
        @NotBlank @Size(max = 200) String name,
        @NotNull @PositiveOrZero @Max(1_000_000) Integer initialStock,
        ProductStatus status) {
}
