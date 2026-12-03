package com.flashguard.locking;

import io.micrometer.core.instrument.MeterRegistry;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.redisson.config.ConstantDelay;
import org.redisson.config.SingleServerConfig;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/** Wires either the Redis-backed lock or, when {@code flashguard.lock.enabled=false}, a no-op lock. */
@Configuration(proxyBeanMethods = false)
public class LockingConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "flashguard.lock", name = "enabled", havingValue = "false")
    InventoryLock disabledInventoryLock() {
        return new DisabledInventoryLock();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "flashguard.lock", name = "enabled", havingValue = "true", matchIfMissing = true)
    static class RedisLocking {

        @Bean(destroyMethod = "shutdown")
        RedissonClient redissonClient(RedisSettings settings) {
            return Redisson.create(redissonConfig(settings));
        }

        @Bean
        InventoryLock redissonInventoryLock(RedissonClient redisson, LockSettings settings, MeterRegistry registry) {
            return new RedissonInventoryLock(redisson, settings, registry);
        }

        @Bean
        RedissonHealthIndicator redisHealthIndicator(RedissonClient redisson, RedisSettings settings) {
            return new RedissonHealthIndicator(redisson, settings.timeout());
        }
    }

    static Config redissonConfig(RedisSettings settings) {
        Config config = new Config();
        // Connect on first use, so the service can start (and sell, in PROCEED mode) while Redis is down.
        config.setLazyInitialization(true);
        SingleServerConfig server = config.useSingleServer()
                .setAddress(settings.address())
                .setDatabase(settings.database())
                .setTimeout(Math.toIntExact(settings.timeout().toMillis()))
                .setConnectTimeout(Math.toIntExact(settings.connectTimeout().toMillis()))
                .setRetryAttempts(settings.retryAttempts())
                .setRetryDelay(new ConstantDelay(settings.retryInterval()))
                .setConnectionPoolSize(settings.connectionPoolSize())
                .setConnectionMinimumIdleSize(settings.connectionMinimumIdleSize());
        if (StringUtils.hasText(settings.username())) {
            server.setUsername(settings.username());
        }
        if (StringUtils.hasText(settings.password())) {
            server.setPassword(settings.password());
        }
        return config;
    }
}
