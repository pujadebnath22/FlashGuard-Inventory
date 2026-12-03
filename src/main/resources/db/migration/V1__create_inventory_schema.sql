-- FlashGuard Inventory schema, version 1.
-- Target: MySQL 8.0.16 or later (CHECK constraints are enforced from 8.0.16).

CREATE TABLE product (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    sku            VARCHAR(64)  NOT NULL,
    name           VARCHAR(200) NOT NULL,
    stock_quantity INT          NOT NULL,
    status         VARCHAR(16)  NOT NULL,
    version        BIGINT       NOT NULL DEFAULT 0,
    created_at     DATETIME(6)  NOT NULL,
    updated_at     DATETIME(6)  NOT NULL,
    CONSTRAINT pk_product PRIMARY KEY (id),
    CONSTRAINT uk_product_sku UNIQUE (sku),
    -- Last line of defence against overselling, independent of application code.
    CONSTRAINT ck_product_stock_non_negative CHECK (stock_quantity >= 0),
    CONSTRAINT ck_product_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE purchase_order (
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    product_id      BIGINT      NOT NULL,
    customer_id     VARCHAR(64) NOT NULL,
    quantity        INT         NOT NULL,
    -- Optional client-supplied key; NULLs do not collide in a MySQL unique index.
    idempotency_key VARCHAR(80) NULL,
    created_at      DATETIME(6) NOT NULL,
    CONSTRAINT pk_purchase_order PRIMARY KEY (id),
    CONSTRAINT uk_purchase_order_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT ck_purchase_order_quantity_positive CHECK (quantity > 0),
    -- Safe with concurrent buyers because the application flushes the product UPDATE (exclusive
    -- row lock) before inserting the order, so the FK check never upgrades a shared lock.
    CONSTRAINT fk_purchase_order_product FOREIGN KEY (product_id) REFERENCES product (id) ON DELETE RESTRICT,
    INDEX ix_purchase_order_product_created (product_id, created_at),
    INDEX ix_purchase_order_customer_created (customer_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
