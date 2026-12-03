package com.flashguard.locking;

/** How a purchase was coordinated. */
public enum LockMode {
    /** The per-product Redis lock was held for the whole transaction. */
    ACQUIRED,
    /** Redis was unreachable; the purchase relied on optimistic locking alone. */
    DEGRADED,
    /** Distributed locking is switched off ({@code flashguard.lock.enabled=false}). */
    DISABLED
}
