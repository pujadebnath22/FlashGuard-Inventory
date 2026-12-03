package com.flashguard.locking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisConnectionException;
import org.redisson.client.RedisException;

class RedissonInventoryLockTest {

    private final RedissonClient redisson = mock(RedissonClient.class);
    private final RLock rLock = mock(RLock.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    @BeforeEach
    void setUp() {
        when(redisson.getLock("flashguard:lock:product:42")).thenReturn(rLock);
    }

    @AfterEach
    void clearInterrupt() {
        Thread.interrupted();
    }

    @Test
    void acquiresWithConfiguredWaitAndLeaseAndReleasesWhenOwned() throws Exception {
        when(rLock.tryLock(1500, 10_000, TimeUnit.MILLISECONDS)).thenReturn(true);
        when(rLock.isHeldByCurrentThread()).thenReturn(true);

        LockHandle handle = lock(RedisFailureMode.PROCEED).acquire(42);
        assertThat(handle.mode()).isEqualTo(LockMode.ACQUIRED);
        handle.close();

        verify(rLock).unlock();
        assertThat(timerCount(RedissonInventoryLock.ACQUIRE_TIMER, "acquired")).isEqualTo(1);
        assertThat(registry.timer(RedissonInventoryLock.HELD_TIMER).count()).isEqualTo(1);
    }

    @Test
    void neverReleasesALockItNoLongerOwns() throws Exception {
        when(rLock.tryLock(anyLong(), anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(rLock.isHeldByCurrentThread()).thenReturn(false); // lease expired, maybe re-acquired by someone else

        lock(RedisFailureMode.PROCEED).acquire(42).close();

        verify(rLock, never()).unlock();
        assertThat(registry.counter(RedissonInventoryLock.LEASE_EXPIRED_COUNTER).count()).isEqualTo(1);
    }

    @Test
    void releaseFailureIsSwallowed() throws Exception {
        when(rLock.tryLock(anyLong(), anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(rLock.isHeldByCurrentThread()).thenReturn(true);
        doThrow(new RedisException("connection reset")).when(rLock).unlock();

        LockHandle handle = lock(RedisFailureMode.PROCEED).acquire(42);

        assertThatCode(handle::close).doesNotThrowAnyException();
    }

    @Test
    void timeoutWhileWaitingMeansBusy() throws Exception {
        when(rLock.tryLock(anyLong(), anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(false);

        assertThatThrownBy(() -> lock(RedisFailureMode.PROCEED).acquire(42))
                .isInstanceOf(InventoryBusyException.class)
                .satisfies(e -> {
                    InventoryBusyException busy = (InventoryBusyException) e;
                    assertThat(busy.code()).isEqualTo("INVENTORY_BUSY");
                    assertThat(busy.retryAfterSeconds()).isEqualTo(1);
                });
        assertThat(timerCount(RedissonInventoryLock.ACQUIRE_TIMER, "busy")).isEqualTo(1);
    }

    @Test
    void redisFailureDegradesToOptimisticLockingInProceedMode() throws Exception {
        when(rLock.tryLock(anyLong(), anyLong(), eq(TimeUnit.MILLISECONDS)))
                .thenThrow(new RedisConnectionException("refused"));

        LockHandle handle = lock(RedisFailureMode.PROCEED).acquire(42);

        assertThat(handle.mode()).isEqualTo(LockMode.DEGRADED);
        handle.close();
        verify(rLock, never()).unlock();
        assertThat(timerCount(RedissonInventoryLock.ACQUIRE_TIMER, "redis_unavailable")).isEqualTo(1);
    }

    @Test
    void redisFailureIsRejectedInRejectMode() throws Exception {
        when(rLock.tryLock(anyLong(), anyLong(), eq(TimeUnit.MILLISECONDS)))
                .thenThrow(new RedisConnectionException("refused"));

        assertThatThrownBy(() -> lock(RedisFailureMode.REJECT).acquire(42))
                .isInstanceOf(LockServiceUnavailableException.class)
                .satisfies(e -> assertThat(((LockServiceUnavailableException) e).code())
                        .isEqualTo("LOCK_SERVICE_UNAVAILABLE"));
    }

    @Test
    void interruptionIsReportedAsBusyAndRestoresTheFlag() throws Exception {
        when(rLock.tryLock(anyLong(), anyLong(), eq(TimeUnit.MILLISECONDS))).thenThrow(new InterruptedException());

        assertThatThrownBy(() -> lock(RedisFailureMode.PROCEED).acquire(42)).isInstanceOf(InventoryBusyException.class);
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
    }

    @Test
    void retryAfterIsRoundedUpToWholeSeconds() {
        assertThat(new InventoryBusyException(1, Duration.ofMillis(1001)).retryAfterSeconds()).isEqualTo(2);
        assertThat(new InventoryBusyException(1, Duration.ofMillis(10)).retryAfterSeconds()).isEqualTo(1);
    }

    @Test
    void disabledLockNeverTouchesRedis() {
        LockHandle handle = new DisabledInventoryLock().acquire(42);
        assertThat(handle.mode()).isEqualTo(LockMode.DISABLED);
        assertThatCode(handle::close).doesNotThrowAnyException();
    }

    private RedissonInventoryLock lock(RedisFailureMode mode) {
        LockSettings settings = new LockSettings(true, Duration.ofMillis(1500), Duration.ofSeconds(10), mode,
                Duration.ofSeconds(1));
        return new RedissonInventoryLock(redisson, settings, registry);
    }

    private long timerCount(String name, String outcome) {
        return registry.timer(name, "outcome", outcome).count();
    }
}
