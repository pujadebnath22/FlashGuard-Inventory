package com.flashguard.catalog.api;

import com.flashguard.catalog.Product;
import com.flashguard.catalog.ProductStatus;
import java.time.Instant;

/** Public representation of a product. {@code available} is true when it is ACTIVE and in stock. */
public record ProductView(
        Long id,
        String sku,
        String name,
        int stockQuantity,
        ProductStatus status,
        boolean available,
        long version,
        Instant createdAt,
        Instant updatedAt) {

    public static ProductView of(Product product) {
        return new ProductView(product.getId(), product.getSku(), product.getName(), product.getStockQuantity(),
                product.getStatus(), product.isAvailable(), product.getVersion(), product.getCreatedAt(),
                product.getUpdatedAt());
    }
}
