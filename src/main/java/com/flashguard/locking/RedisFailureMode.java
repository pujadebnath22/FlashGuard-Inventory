package com.flashguard.locking;

/** What a purchase does when Redis cannot be reached while acquiring the lock. */
public enum RedisFailureMode {
    /** Continue without the lock; optimistic locking still prevents overselling. */
    PROCEED,
    /** Reject the purchase with 503 so clients retry later. */
    REJECT
}
