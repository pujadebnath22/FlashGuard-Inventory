package com.flashguard.locking;

import com.flashguard.common.error.DomainException;
import java.time.Duration;
import org.springframework.http.HttpStatus;

/** The product lock could not be taken in time; the client should retry after {@link #retryAfterSeconds()}. */
public class InventoryBusyException extends DomainException {

    private final long retryAfterSeconds;

    public InventoryBusyException(long productId, Duration retryAfter) {
        this("INVENTORY_BUSY", "Product " + productId + " is busy; retry shortly.", productId, retryAfter);
    }

    protected InventoryBusyException(String code, String message, long productId, Duration retryAfter) {
        super(HttpStatus.SERVICE_UNAVAILABLE, code, message, detailsOf("productId", productId));
        this.retryAfterSeconds = Math.max(1, (retryAfter.toMillis() + 999) / 1000);
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
