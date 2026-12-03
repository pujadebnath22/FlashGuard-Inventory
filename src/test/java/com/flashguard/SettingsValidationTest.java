package com.flashguard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.flashguard.locking.LockSettings;
import com.flashguard.locking.RedisFailureMode;
import com.flashguard.locking.RedisSettings;
import com.flashguard.ordering.PurchaseSettings;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** Invalid configuration must stop startup with a message that names the problem. */
class SettingsValidationTest {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties({PurchaseSettings.class, LockSettings.class, RedisSettings.class})
    static class SettingsOnly {
    }

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(SettingsOnly.class);

    @Test
    void defaultsAreValid() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(PurchaseSettings.class).maxQuantityPerOrder()).isEqualTo(5);
            LockSettings lock = context.getBean(LockSettings.class);
            assertThat(lock.redisFailureMode()).isEqualTo(RedisFailureMode.PROCEED);
            assertThat(lock.leaseTime()).isEqualTo(Duration.ofSeconds(10));
            assertThat(context.getBean(RedisSettings.class).address()).isEqualTo("redis://localhost:6379");
        });
    }

    @Test
    void zeroAttemptsIsRejected() {
        assertFails("flashguard.purchase.max-attempts=0", "maxAttempts");
    }

    @Test
    void backoffMaxBelowInitialIsRejected() {
        runner.withPropertyValues("flashguard.purchase.backoff-initial=50ms", "flashguard.purchase.backoff-max=10ms")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().hasStackTraceContaining("backoff-max must be >= backoff-initial"));
    }

    @Test
    void zeroLeaseIsRejected() {
        runner.withPropertyValues("flashguard.lock.lease-time=0s")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().hasStackTraceContaining("lease-time must be positive"));
    }

    @Test
    void unknownFailureModeIsRejected() {
        runner.withPropertyValues("flashguard.lock.redis-failure-mode=MAYBE")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void redisAddressWithoutSchemeIsRejected() {
        assertFails("flashguard.redis.address=localhost:6379", "address");
    }

    @Test
    void minimumIdleAbovePoolSizeIsRejected() {
        runner.withPropertyValues("flashguard.redis.connection-pool-size=2",
                        "flashguard.redis.connection-minimum-idle-size=3")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().hasStackTraceContaining("connection-minimum-idle-size"));
    }

    @Test
    void missingDatabaseUrlStopsTheApplication() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(FlashGuardApplication.class)
                .properties("server.port=0", "management.server.port=0", "spring.main.banner-mode=off")
                .run().close())
                .hasStackTraceContaining("Failed to determine a suitable driver class");
    }

    private void assertFails(String property, String expectedInMessage) {
        runner.withPropertyValues(property)
                .run(context -> assertThat(context).hasFailed().getFailure().hasStackTraceContaining(expectedInMessage));
    }
}
