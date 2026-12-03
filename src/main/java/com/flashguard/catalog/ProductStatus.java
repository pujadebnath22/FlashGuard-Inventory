package com.flashguard.catalog;

/** Whether a product can currently be bought. Stored as text and guarded by a CHECK constraint. */
public enum ProductStatus {
    ACTIVE,
    INACTIVE
}
