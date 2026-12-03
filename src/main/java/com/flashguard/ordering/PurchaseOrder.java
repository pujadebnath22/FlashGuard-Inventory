package com.flashguard.ordering;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.Objects;

/**
 * A confirmed purchase of {@code quantity} units of one product. Immutable once written. An optional
 * idempotency key is unique per customer (V2 migration).
 */
@Entity
@Table(name = "purchase_order", uniqueConstraints = @UniqueConstraint(
        name = "uk_purchase_order_customer_idempotency_key", columnNames = {"customer_id", "idempotency_key"}))
public class PurchaseOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "product_id", nullable = false, updatable = false)
    private Long productId;

    @Column(name = "customer_id", nullable = false, updatable = false, length = 64)
    private String customerId;

    @Column(name = "quantity", nullable = false, updatable = false)
    private int quantity;

    @Column(name = "idempotency_key", updatable = false, length = 80)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** For JPA only. */
    protected PurchaseOrder() {
    }

    public PurchaseOrder(long productId, String customerId, int quantity, String idempotencyKey, Instant createdAt) {
        this.productId = productId;
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.quantity = quantity;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    /** True if {@code command} asks for exactly what this order recorded. */
    public boolean matches(PurchaseCommand command) {
        return productId == command.productId()
                && customerId.equals(command.customerId())
                && quantity == command.quantity();
    }

    public Long getId() {
        return id;
    }

    public Long getProductId() {
        return productId;
    }

    public String getCustomerId() {
        return customerId;
    }

    public int getQuantity() {
        return quantity;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
