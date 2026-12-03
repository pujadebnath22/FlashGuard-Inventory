package com.flashguard.locking;

import java.time.Duration;

/** Redis is unreachable and {@code flashguard.lock.redis-failure-mode=REJECT}. */
public class LockServiceUnavailableException extends InventoryBusyException {

    public LockServiceUnavailableException(long productId, Duration retryAfter) {
        super("LOCK_SERVICE_UNAVAILABLE", "Purchases are temporarily unavailable; retry shortly.", productId,
                retryAfter);
    }
}
