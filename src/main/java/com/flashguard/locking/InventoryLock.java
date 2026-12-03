package com.flashguard.locking;

/**
 * Supplementary, per-product mutual exclusion around a purchase.
 *
 * <p>This lock only reduces contention so that buyers of the same product are served one at a time
 * instead of colliding on the optimistic version check. It is <strong>not</strong> what keeps stock
 * correct: the database transaction and the JPA {@code @Version} check do that, whether or not the
 * lock was held.
 */
public interface InventoryLock {

    /**
     * Acquires the lock for {@code productId}. The returned handle must be closed (it releases the
     * lock if, and only if, the caller still owns it).
     *
     * @throws InventoryBusyException if the lock was not obtained within the configured wait time
     * @throws LockServiceUnavailableException if Redis is unreachable and the failure mode is REJECT
     */
    LockHandle acquire(long productId);
}
