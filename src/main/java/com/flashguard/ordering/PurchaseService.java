package com.flashguard.ordering;

import com.flashguard.catalog.InsufficientStockException;
import com.flashguard.catalog.ProductNotFoundException;
import com.flashguard.catalog.ProductUnavailableException;
import com.flashguard.locking.InventoryBusyException;
import com.flashguard.locking.InventoryLock;
import com.flashguard.locking.LockHandle;
import com.flashguard.locking.LockServiceUnavailableException;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;

/**
 * Coordinates a purchase: per-order limit, then the supplementary product lock, then up to
 * {@code maxAttempts} transactional attempts with jittered exponential backoff between optimistic
 * conflicts.
 *
 * <p>This class is intentionally not transactional. Waiting for the lock or backing off never holds a
 * database connection, and every retry starts a new transaction that re-reads committed stock.
 */
@Service
public class PurchaseService {

    static final String PURCHASES_COUNTER = "flashguard.purchases";
    static final String RETRIES_COUNTER = "flashguard.purchase.retries";

    private final InventoryLock inventoryLock;
    private final PurchaseTransaction transaction;
    private final PurchaseOrderRepository orders;
    private final PurchaseSettings settings;
    private final MeterRegistry registry;

    public PurchaseService(InventoryLock inventoryLock, PurchaseTransaction transaction, PurchaseOrderRepository orders,
            PurchaseSettings settings, MeterRegistry registry) {
        this.inventoryLock = inventoryLock;
        this.transaction = transaction;
        this.orders = orders;
        this.settings = settings;
        this.registry = registry;
        for (String outcome : List.of("created", "replayed", "insufficient_stock", "unavailable", "not_found",
                "busy", "lock_unavailable", "conflict", "limit_exceeded", "idempotency_conflict", "error")) {
            registry.counter(PURCHASES_COUNTER, "outcome", outcome);
        }
        registry.counter(RETRIES_COUNTER);
    }

    public PurchaseOutcome purchase(PurchaseCommand command) {
        try {
            PurchaseOutcome outcome = coordinate(command);
            count(outcome.replayed() ? "replayed" : "created");
            return outcome;
        } catch (RuntimeException failure) {
            count(outcomeOf(failure));
            throw failure;
        }
    }

    @SuppressWarnings("try") // the handle is only used for its close(), which releases the lock
    private PurchaseOutcome coordinate(PurchaseCommand command) {
        if (command.quantity() > settings.maxQuantityPerOrder()) {
            throw new QuantityLimitExceededException(command.quantity(), settings.maxQuantityPerOrder());
        }
        try (LockHandle ignored = inventoryLock.acquire(command.productId())) {
            return attemptWithRetries(command);
        }
    }

    private PurchaseOutcome attemptWithRetries(PurchaseCommand command) {
        for (int attempt = 1; ; attempt++) {
            try {
                return transaction.execute(command);
            } catch (ObjectOptimisticLockingFailureException conflict) {
                if (attempt >= settings.maxAttempts()) {
                    throw new ConcurrentPurchaseException(command.productId(), attempt);
                }
                registry.counter(RETRIES_COUNTER).increment();
                backOff(attempt, command.productId());
            } catch (DataIntegrityViolationException violation) {
                // Two requests from one customer with the same idempotency key raced past the
                // in-transaction lookup; the unique (customer_id, idempotency_key) index let exactly
                // one commit. Return that one.
                if (command.idempotencyKey() == null) {
                    throw violation;
                }
                return orders.findByCustomerIdAndIdempotencyKey(command.customerId(), command.idempotencyKey())
                        .map(previous -> PurchaseTransaction.replay(previous, command))
                        .orElseThrow(() -> violation);
            }
        }
    }

    /** Full-jitter exponential backoff: a random pause in [0, min(max, initial * 2^(attempt-1))]. */
    private void backOff(int attempt, long productId) {
        long initial = settings.backoffInitial().toMillis();
        long ceiling = Math.min(settings.backoffMax().toMillis(), initial * (1L << Math.min(attempt - 1, 20)));
        if (ceiling <= 0) {
            return;
        }
        try {
            Thread.sleep(ThreadLocalRandom.current().nextLong(ceiling + 1));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ConcurrentPurchaseException(productId, attempt);
        }
    }

    private void count(String outcome) {
        registry.counter(PURCHASES_COUNTER, "outcome", outcome).increment();
    }

    private static String outcomeOf(RuntimeException failure) {
        return switch (failure) {
            case InsufficientStockException e -> "insufficient_stock";
            case ProductUnavailableException e -> "unavailable";
            case ProductNotFoundException e -> "not_found";
            case LockServiceUnavailableException e -> "lock_unavailable";
            case InventoryBusyException e -> "busy";
            case ConcurrentPurchaseException e -> "conflict";
            case QuantityLimitExceededException e -> "limit_exceeded";
            case IdempotencyKeyReusedException e -> "idempotency_conflict";
            default -> "error";
        };
    }
}
