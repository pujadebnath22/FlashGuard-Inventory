package com.flashguard.ordering;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.flashguard.catalog.InsufficientStockException;
import com.flashguard.locking.InventoryBusyException;
import com.flashguard.locking.InventoryLock;
import com.flashguard.locking.LockHandle;
import com.flashguard.locking.LockMode;
import com.flashguard.ordering.api.OrderView;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

class PurchaseServiceTest {

    private static final Instant NOW = Instant.parse("2026-03-01T10:00:00Z");
    private static final PurchaseCommand COMMAND = new PurchaseCommand(7L, "customer-1", 2, null);
    private static final PurchaseOutcome CREATED =
            new PurchaseOutcome(new OrderView(100L, 7L, "customer-1", 2, NOW), false);

    private final InventoryLock lock = mock(InventoryLock.class);
    private final LockHandle handle = mock(LockHandle.class);
    private final PurchaseTransaction transaction = mock(PurchaseTransaction.class);
    private final PurchaseOrderRepository orders = mock(PurchaseOrderRepository.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private PurchaseService service;

    @BeforeEach
    void setUp() {
        // Zero backoff keeps the retry tests fast; three attempts in total.
        PurchaseSettings settings = new PurchaseSettings(5, 3, Duration.ZERO, Duration.ZERO);
        service = new PurchaseService(lock, transaction, orders, settings, registry);
        when(lock.acquire(anyLong())).thenReturn(handle);
        when(handle.mode()).thenReturn(LockMode.ACQUIRED);
    }

    @Test
    void successfulPurchaseRunsInsideTheLockAndReleasesIt() {
        when(transaction.execute(COMMAND)).thenReturn(CREATED);

        PurchaseOutcome outcome = service.purchase(COMMAND);

        assertThat(outcome).isEqualTo(CREATED);
        verify(lock).acquire(7L);
        verify(transaction, times(1)).execute(COMMAND);
        verify(handle).close();
        assertThat(purchases("created")).isEqualTo(1);
    }

    @Test
    void businessFailureStillReleasesTheLock() {
        when(transaction.execute(COMMAND)).thenThrow(new InsufficientStockException(7L, 2, 1));

        assertThatThrownBy(() -> service.purchase(COMMAND)).isInstanceOf(InsufficientStockException.class);

        verify(handle).close();
        verify(transaction, times(1)).execute(COMMAND);
        assertThat(purchases("insufficient_stock")).isEqualTo(1);
    }

    @Test
    void optimisticConflictIsRetriedInAFreshTransaction() {
        when(transaction.execute(COMMAND))
                .thenThrow(new ObjectOptimisticLockingFailureException("Product", 7L))
                .thenReturn(CREATED);

        PurchaseOutcome outcome = service.purchase(COMMAND);

        assertThat(outcome).isEqualTo(CREATED);
        verify(transaction, times(2)).execute(COMMAND);
        assertThat(registry.counter(PurchaseService.RETRIES_COUNTER).count()).isEqualTo(1);
        verify(handle).close();
    }

    @Test
    void persistentConflictGivesUpAfterMaxAttempts() {
        when(transaction.execute(COMMAND)).thenThrow(new ObjectOptimisticLockingFailureException("Product", 7L));

        assertThatThrownBy(() -> service.purchase(COMMAND))
                .isInstanceOf(ConcurrentPurchaseException.class)
                .satisfies(e -> assertThat(((ConcurrentPurchaseException) e).details()).containsEntry("attempts", 3));

        verify(transaction, times(3)).execute(COMMAND);
        assertThat(registry.counter(PurchaseService.RETRIES_COUNTER).count()).isEqualTo(2);
        assertThat(purchases("conflict")).isEqualTo(1);
        verify(handle).close();
    }

    @Test
    void busyLockFailsFastWithoutTouchingTheDatabase() {
        when(lock.acquire(7L)).thenThrow(new InventoryBusyException(7L, Duration.ofSeconds(1)));

        assertThatThrownBy(() -> service.purchase(COMMAND)).isInstanceOf(InventoryBusyException.class);

        verifyNoInteractions(transaction);
        assertThat(purchases("busy")).isEqualTo(1);
    }

    @Test
    void degradedLockStillPurchases() {
        LockHandle degraded = LockHandle.withoutLock(LockMode.DEGRADED);
        when(lock.acquire(7L)).thenReturn(degraded);
        when(transaction.execute(COMMAND)).thenReturn(CREATED);

        assertThat(service.purchase(COMMAND)).isEqualTo(CREATED);
    }

    @Test
    void quantityAboveThePerOrderLimitIsRejectedBeforeLocking() {
        PurchaseCommand tooMany = new PurchaseCommand(7L, "customer-1", 6, null);

        assertThatThrownBy(() -> service.purchase(tooMany))
                .isInstanceOf(QuantityLimitExceededException.class)
                .satisfies(e -> assertThat(((QuantityLimitExceededException) e).details())
                        .containsEntry("maxQuantityPerOrder", 5));

        verify(lock, never()).acquire(anyLong());
        verifyNoInteractions(transaction);
        assertThat(purchases("limit_exceeded")).isEqualTo(1);
    }

    @Test
    void racingDuplicateIdempotencyKeyReturnsTheStoredOrder() {
        PurchaseCommand keyed = new PurchaseCommand(7L, "customer-1", 2, "key-12345678");
        PurchaseOrder stored = new PurchaseOrder(7L, "customer-1", 2, "key-12345678", NOW);
        when(transaction.execute(keyed)).thenThrow(new DataIntegrityViolationException("uk_purchase_order_idempotency_key"));
        when(orders.findByCustomerIdAndIdempotencyKey("customer-1", "key-12345678")).thenReturn(Optional.of(stored));

        PurchaseOutcome outcome = service.purchase(keyed);

        assertThat(outcome.replayed()).isTrue();
        assertThat(outcome.order().quantity()).isEqualTo(2);
        assertThat(purchases("replayed")).isEqualTo(1);
    }

    @Test
    void racingDuplicateKeyForADifferentRequestIsRejected() {
        PurchaseCommand keyed = new PurchaseCommand(7L, "customer-1", 2, "key-12345678");
        PurchaseOrder storedForOtherRequest = new PurchaseOrder(7L, "customer-1", 1, "key-12345678", NOW);
        when(transaction.execute(keyed)).thenThrow(new DataIntegrityViolationException("duplicate"));
        when(orders.findByCustomerIdAndIdempotencyKey("customer-1", "key-12345678")).thenReturn(Optional.of(storedForOtherRequest));

        assertThatThrownBy(() -> service.purchase(keyed)).isInstanceOf(IdempotencyKeyReusedException.class);
        assertThat(purchases("idempotency_conflict")).isEqualTo(1);
    }

    @Test
    void integrityViolationWithoutIdempotencyKeyPropagates() {
        when(transaction.execute(COMMAND)).thenThrow(new DataIntegrityViolationException("fk"));

        assertThatThrownBy(() -> service.purchase(COMMAND)).isInstanceOf(DataIntegrityViolationException.class);
        verifyNoInteractions(orders);
        assertThat(purchases("error")).isEqualTo(1);
        verify(handle).close();
    }

    private double purchases(String outcome) {
        return registry.counter(PurchaseService.PURCHASES_COUNTER, "outcome", outcome).count();
    }
}
