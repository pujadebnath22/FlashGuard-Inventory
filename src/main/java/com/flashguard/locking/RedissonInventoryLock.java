package com.flashguard.locking;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link InventoryLock} backed by a Redisson {@link RLock} per product.
 *
 * <p>Ownership: Redisson records the owner of each lock as client id plus thread id. A handle only
 * calls {@code unlock()} after {@code isHeldByCurrentThread()} confirms ownership, so a request whose
 * lease expired can never release a lock that another request has since acquired.
 */
public class RedissonInventoryLock implements InventoryLock {

    static final String KEY_PREFIX = "flashguard:lock:product:";
    static final String ACQUIRE_TIMER = "flashguard.lock.acquire";
    static final String HELD_TIMER = "flashguard.lock.held";
    static final String LEASE_EXPIRED_COUNTER = "flashguard.lock.lease.expired";

    private static final Logger log = LoggerFactory.getLogger(RedissonInventoryLock.class);

    private final RedissonClient redisson;
    private final LockSettings settings;
    private final MeterRegistry registry;

    public RedissonInventoryLock(RedissonClient redisson, LockSettings settings, MeterRegistry registry) {
        this.redisson = redisson;
        this.settings = settings;
        this.registry = registry;
        // Publish every series at zero so dashboards and rate() queries see them from startup.
        for (String outcome : List.of("acquired", "busy", "redis_unavailable", "interrupted")) {
            registry.timer(ACQUIRE_TIMER, "outcome", outcome);
        }
        registry.timer(HELD_TIMER);
        registry.counter(LEASE_EXPIRED_COUNTER);
    }

    static String keyFor(long productId) {
        return KEY_PREFIX + productId;
    }

    @Override
    public LockHandle acquire(long productId) {
        RLock lock = redisson.getLock(keyFor(productId));
        long started = System.nanoTime();
        boolean acquired;
        try {
            acquired = lock.tryLock(settings.waitTime().toMillis(), settings.leaseTime().toMillis(),
                    TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            recordAcquire("interrupted", started);
            throw new InventoryBusyException(productId, settings.retryAfter());
        } catch (RedisException redisDown) {
            recordAcquire("redis_unavailable", started);
            if (settings.redisFailureMode() == RedisFailureMode.REJECT) {
                throw new LockServiceUnavailableException(productId, settings.retryAfter());
            }
            log.warn("Redis lock unavailable for product {}; continuing with optimistic locking only: {}",
                    productId, redisDown.toString());
            return LockHandle.withoutLock(LockMode.DEGRADED);
        }
        if (!acquired) {
            recordAcquire("busy", started);
            throw new InventoryBusyException(productId, settings.retryAfter());
        }
        recordAcquire("acquired", started);
        return new HeldLock(lock, productId, System.nanoTime());
    }

    private void recordAcquire(String outcome, long startedNanos) {
        registry.timer(ACQUIRE_TIMER, "outcome", outcome).record(System.nanoTime() - startedNanos, TimeUnit.NANOSECONDS);
    }

    private final class HeldLock implements LockHandle {

        private final RLock lock;
        private final long productId;
        private final long acquiredNanos;

        private HeldLock(RLock lock, long productId, long acquiredNanos) {
            this.lock = lock;
            this.productId = productId;
            this.acquiredNanos = acquiredNanos;
        }

        @Override
        public LockMode mode() {
            return LockMode.ACQUIRED;
        }

        @Override
        public void close() {
            try {
                if (lock.isHeldByCurrentThread()) {
                    lock.unlock();
                } else {
                    registry.counter(LEASE_EXPIRED_COUNTER).increment();
                    log.warn("Lock lease for product {} expired before release; not unlocking", productId);
                }
            } catch (RedisException | IllegalMonitorStateException releaseFailure) {
                // The transaction already finished; the key expires with its lease.
                log.warn("Could not release lock for product {}: {}", productId, releaseFailure.toString());
            } finally {
                registry.timer(HELD_TIMER).record(System.nanoTime() - acquiredNanos, TimeUnit.NANOSECONDS);
            }
        }
    }
}
