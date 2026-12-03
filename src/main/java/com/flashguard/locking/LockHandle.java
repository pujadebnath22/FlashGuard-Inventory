package com.flashguard.locking;

/** A held (or deliberately not held) inventory lock. Closing it never throws. */
public interface LockHandle extends AutoCloseable {

    LockMode mode();

    @Override
    void close();

    /** A handle for purchases that run without a distributed lock. */
    static LockHandle withoutLock(LockMode mode) {
        return new LockHandle() {
            @Override
            public LockMode mode() {
                return mode;
            }

            @Override
            public void close() {
                // Nothing was acquired, so there is nothing to release.
            }
        };
    }
}
