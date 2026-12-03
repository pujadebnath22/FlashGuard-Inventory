package com.flashguard.locking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.redisson.api.redisnode.RedisNodes;
import org.redisson.api.redisnode.RedisSingle;
import org.redisson.client.RedisConnectionException;
import org.springframework.boot.actuate.health.Status;

class RedissonHealthIndicatorTest {

    private final RedissonClient redisson = mock(RedissonClient.class);
    private final RedisSingle nodes = mock(RedisSingle.class);
    private final RedissonHealthIndicator indicator = new RedissonHealthIndicator(redisson, Duration.ofSeconds(1));

    @BeforeEach
    void setUp() {
        when(redisson.getRedisNodes(RedisNodes.SINGLE)).thenReturn(nodes);
    }

    @Test
    void upWhenPingSucceeds() {
        when(nodes.pingAll(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
    }

    @Test
    void downWhenPingFails() {
        when(nodes.pingAll(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(false);
        assertThat(indicator.health().getStatus()).isEqualTo(Status.DOWN);
    }

    @Test
    void downWhenRedisIsUnreachable() {
        when(nodes.pingAll(anyLong(), eq(TimeUnit.MILLISECONDS))).thenThrow(new RedisConnectionException("refused"));
        assertThat(indicator.health().getStatus()).isEqualTo(Status.DOWN);
    }
}
