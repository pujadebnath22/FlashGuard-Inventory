package com.flashguard.locking;

/** Used when {@code flashguard.lock.enabled=false}: every purchase relies on optimistic locking alone. */
public class DisabledInventoryLock implements InventoryLock {

    @Override
    public LockHandle acquire(long productId) {
        return LockHandle.withoutLock(LockMode.DISABLED);
    }
}
