package com.finflow;

import com.finflow.support.ApiClient;
import com.finflow.support.PostgresTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;

import java.util.Map;
import java.util.UUID;

import static com.finflow.support.ApiClient.concurrently;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * C1: with Redis down, the database alone keeps one outcome per key. Uses its own Redis,
 * because the test stops it.
 */
class RedisOutageTest extends PostgresTest {

    private static final GenericContainer<?> REDIS =
            new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        REDIS.start();
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Test
    void paymentsStayCorrectAndPromptAfterRedisStops() {
        var merchant = api.newMerchant();
        var apiKey = Map.of("X-API-Key", api.newApiKey(merchant));
        String completedKey = UUID.randomUUID().toString();
        var completed = api.pay(apiKey, 1_000, completedKey);
        assertThat(completed.status()).isEqualTo(201);

        REDIS.stop();

        long start = System.nanoTime();
        var replay = api.pay(apiKey, 1_000, completedKey);
        var fresh = api.pay(apiKey, 1_000, UUID.randomUUID().toString());
        long millisForTwo = (System.nanoTime() - start) / 1_000_000;
        System.out.println("Two requests with Redis down took " + millisForTwo + " ms");

        assertThat(replay.status()).isEqualTo(201);
        assertThat(replay.id()).isEqualTo(completed.id());
        assertThat(fresh.status()).isEqualTo(201);
        assertThat(millisForTwo).as("Redis commands must fail fast, not wait for timeouts").isLessThan(2_000);

        String contendedKey = UUID.randomUUID().toString();
        var responses = concurrently(50, () -> api.pay(merchant, 1_000, contendedKey));

        assertThat(responses).extracting(ApiClient.Response::status).containsOnly(201);
        assertThat(responses).extracting(ApiClient.Response::id).containsOnly(responses.get(0).id());
        assertThat(paymentRows(merchant)).isEqualTo(3);
        assertThat(ledgerRows(merchant)).isEqualTo(6);

        // The velocity rule reads PostgreSQL, so it still applies.
        var burster = api.newMerchant();
        for (int i = 0; i < 10; i++) {
            api.pay(burster, 1_000_000, UUID.randomUUID().toString());
        }
        var eleventh = api.pay(burster, 1_000_000, UUID.randomUUID().toString());
        assertThat(eleventh.body().get("status").asText()).isEqualTo("FAILED");
    }
}
