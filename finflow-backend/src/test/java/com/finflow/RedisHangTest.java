package com.finflow;

import com.finflow.support.ApiClient;
import com.finflow.support.PostgresTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;

import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Redis that accepts connections but never answers (the container is paused). Unlike a stopped
 * Redis, commands cannot be rejected up front, so each one costs the command timeout.
 */
class RedisHangTest extends PostgresTest {

    private static final long LIMIT_MILLIS = 2_000;

    private static final GenericContainer<?> REDIS =
            new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        REDIS.start();
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Test
    void paymentsStayCorrectWhileRedisHangsAndRecoverAfterwards() {
        var merchant = api.newMerchant();
        var apiKey = Map.of("X-API-Key", api.newApiKey(merchant));
        String completedKey = UUID.randomUUID().toString();
        var completed = api.pay(apiKey, 1_000, completedKey);

        ApiClient.Response replay;
        ApiClient.Response fresh;
        long replayMillis;
        long freshMillis;
        REDIS.getDockerClient().pauseContainerCmd(REDIS.getContainerId()).exec();
        try {
            long start = System.nanoTime();
            replay = api.pay(apiKey, 1_000, completedKey);
            replayMillis = millisSince(start);
            start = System.nanoTime();
            fresh = api.pay(apiKey, 1_000, UUID.randomUUID().toString());
            freshMillis = millisSince(start);
        } finally {
            REDIS.getDockerClient().unpauseContainerCmd(REDIS.getContainerId()).exec();
        }
        System.out.println("MEASURE Redis hung, API key: replay " + replayMillis + " ms, new payment "
                + freshMillis + " ms");

        assertThat(replay.status()).isEqualTo(201);
        assertThat(replay.id()).isEqualTo(completed.id());
        assertThat(fresh.status()).isEqualTo(201);
        assertThat(paymentRows(merchant)).isEqualTo(2);
        assertThat(ledgerRows(merchant)).isEqualTo(4);
        assertThat(replayMillis).isLessThan(LIMIT_MILLIS);
        assertThat(freshMillis).isLessThan(LIMIT_MILLIS);

        // Once Redis answers again it is used again: the new key is cached and no lock is left.
        String afterKey = UUID.randomUUID().toString();
        assertThat(api.pay(apiKey, 1_000, afterKey).status()).isEqualTo(201);
        var redisKeys = (Supplier<String>) () -> {
            try {
                return REDIS.execInContainer("redis-cli", "--scan", "--pattern", "*" + afterKey).getStdout().trim();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        assertThat(redisKeys.get()).isEqualTo("idempotency:" + merchant.id() + ":" + afterKey);
    }

    private static long millisSince(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }
}
