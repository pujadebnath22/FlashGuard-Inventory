package com.flashguard.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class ProductTest {

    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant T1 = Instant.parse("2026-01-01T00:05:00Z");

    @Test
    void withdrawReducesStockAndTouchesUpdatedAt() {
        Product product = new Product("SKU-1", "Widget", 5, ProductStatus.ACTIVE, T0);

        product.withdraw(2, T1);

        assertThat(product.getStockQuantity()).isEqualTo(3);
        assertThat(product.getUpdatedAt()).isEqualTo(T1);
        assertThat(product.getCreatedAt()).isEqualTo(T0);
    }

    @Test
    void withdrawingTheLastUnitsLeavesZeroAndMakesProductUnavailable() {
        Product product = new Product("SKU-1", "Widget", 2, ProductStatus.ACTIVE, T0);

        product.withdraw(2, T1);

        assertThat(product.getStockQuantity()).isZero();
        assertThat(product.isAvailable()).isFalse();
    }

    @Test
    void withdrawingMoreThanStockFailsAndChangesNothing() {
        Product product = new Product("SKU-1", "Widget", 2, ProductStatus.ACTIVE, T0);

        assertThatThrownBy(() -> product.withdraw(3, T1))
                .isInstanceOf(InsufficientStockException.class)
                .satisfies(e -> assertThat(((InsufficientStockException) e).details())
                        .containsEntry("requested", 3).containsEntry("available", 2));
        assertThat(product.getStockQuantity()).isEqualTo(2);
        assertThat(product.getUpdatedAt()).isEqualTo(T0);
    }

    @Test
    void inactiveProductCannotBeBought() {
        Product product = new Product("SKU-1", "Widget", 10, ProductStatus.INACTIVE, T0);

        assertThatThrownBy(() -> product.withdraw(1, T1)).isInstanceOf(ProductUnavailableException.class);
        assertThat(product.getStockQuantity()).isEqualTo(10);
        assertThat(product.isAvailable()).isFalse();
    }

    @Test
    void nonPositiveQuantitiesAreRejected() {
        Product product = new Product("SKU-1", "Widget", 10, ProductStatus.ACTIVE, T0);

        assertThatThrownBy(() -> product.withdraw(0, T1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> product.withdraw(-1, T1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> product.restock(0, T1)).isInstanceOf(IllegalArgumentException.class);
        assertThat(product.getStockQuantity()).isEqualTo(10);
    }

    @Test
    void negativeInitialStockIsRejected() {
        assertThatThrownBy(() -> new Product("SKU-1", "Widget", -1, ProductStatus.ACTIVE, T0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void restockUpToExactlyTheMaximumIsAllowed() {
        Product product = new Product("SKU-1", "Widget", Integer.MAX_VALUE - 1, ProductStatus.ACTIVE, T0);

        product.restock(1, T1);

        assertThat(product.getStockQuantity()).isEqualTo(Integer.MAX_VALUE);
        assertThat(product.getUpdatedAt()).isEqualTo(T1);
    }

    @Test
    void restockPastTheMaximumIsRejectedAndChangesNothing() {
        Product atMax = new Product("SKU-1", "Widget", Integer.MAX_VALUE, ProductStatus.ACTIVE, T0);
        Product nearMax = new Product("SKU-2", "Widget", Integer.MAX_VALUE - 10, ProductStatus.ACTIVE, T0);

        assertThatThrownBy(() -> atMax.restock(1, T1))
                .isInstanceOf(StockLimitExceededException.class)
                .satisfies(e -> assertThat(((StockLimitExceededException) e).details())
                        .containsEntry("currentStock", Integer.MAX_VALUE)
                        .containsEntry("requested", 1)
                        .containsEntry("maximumStock", Integer.MAX_VALUE));
        assertThatThrownBy(() -> nearMax.restock(11, T1)).isInstanceOf(StockLimitExceededException.class);
        assertThatThrownBy(() -> nearMax.restock(Integer.MAX_VALUE, T1))
                .isInstanceOf(StockLimitExceededException.class);

        assertThat(atMax.getStockQuantity()).isEqualTo(Integer.MAX_VALUE);
        assertThat(nearMax.getStockQuantity()).isEqualTo(Integer.MAX_VALUE - 10);
        assertThat(nearMax.getUpdatedAt()).isEqualTo(T0);
    }

    @Test
    void statusChangeControlsAvailability() {
        Product product = new Product("SKU-1", "Widget", 1, ProductStatus.ACTIVE, T0);
        assertThat(product.isAvailable()).isTrue();

        product.changeStatus(ProductStatus.INACTIVE, T1);

        assertThat(product.isAvailable()).isFalse();
        assertThat(product.getUpdatedAt()).isEqualTo(T1);
    }
}
