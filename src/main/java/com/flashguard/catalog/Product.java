package com.flashguard.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A sellable item and its stock level.
 *
 * <p>The {@link Version} column makes every stock change a compare-and-set: an UPDATE written from a
 * stale read matches zero rows and fails, so two concurrent buyers can never both consume the same
 * unit. The stock invariant ({@code stockQuantity >= 0}) is enforced here and again by a database
 * CHECK constraint.
 */
@Entity
@Table(name = "product")
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sku", nullable = false, length = 64, unique = true)
    private String sku;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "stock_quantity", nullable = false)
    private int stockQuantity;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 16)
    private ProductStatus status;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** For JPA only. */
    protected Product() {
    }

    public Product(String sku, String name, int initialStock, ProductStatus status, Instant now) {
        if (initialStock < 0) {
            throw new IllegalArgumentException("initial stock must not be negative");
        }
        this.sku = Objects.requireNonNull(sku, "sku");
        this.name = Objects.requireNonNull(name, "name");
        this.stockQuantity = initialStock;
        this.status = Objects.requireNonNull(status, "status");
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    /**
     * Takes {@code quantity} units out of stock.
     *
     * @throws ProductUnavailableException if the product is not {@link ProductStatus#ACTIVE}
     * @throws InsufficientStockException if fewer than {@code quantity} units remain
     */
    public void withdraw(int quantity, Instant now) {
        requirePositive(quantity);
        if (status != ProductStatus.ACTIVE) {
            throw new ProductUnavailableException(id);
        }
        if (quantity > stockQuantity) {
            throw new InsufficientStockException(id, quantity, stockQuantity);
        }
        stockQuantity -= quantity;
        updatedAt = now;
    }

    /**
     * Adds {@code quantity} units to stock.
     *
     * @throws StockLimitExceededException if the result would exceed {@link Integer#MAX_VALUE}; stock is unchanged
     */
    public void restock(int quantity, Instant now) {
        requirePositive(quantity);
        if (quantity > Integer.MAX_VALUE - stockQuantity) {
            throw new StockLimitExceededException(id, stockQuantity, quantity);
        }
        stockQuantity += quantity;
        updatedAt = now;
    }

    public void changeStatus(ProductStatus newStatus, Instant now) {
        status = Objects.requireNonNull(newStatus, "newStatus");
        updatedAt = now;
    }

    public boolean isAvailable() {
        return status == ProductStatus.ACTIVE && stockQuantity > 0;
    }

    private static void requirePositive(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
    }

    public Long getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public String getName() {
        return name;
    }

    public int getStockQuantity() {
        return stockQuantity;
    }

    public ProductStatus getStatus() {
        return status;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
