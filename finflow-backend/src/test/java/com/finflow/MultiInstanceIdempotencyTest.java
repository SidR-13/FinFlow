package com.finflow;

import com.finflow.support.ApiClient;
import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static com.finflow.support.ApiClient.concurrently;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * C1 across instances: a second application (its own beans, connection pools and port) shares only
 * PostgreSQL and Redis with the first. Both run in one JVM.
 */
class MultiInstanceIdempotencyTest extends IntegrationTest {

    private static ConfigurableApplicationContext second;
    private static ApiClient secondApi;

    @BeforeAll
    static void startSecondInstance() {
        second = new SpringApplicationBuilder(FinflowBackendApplication.class).run(
                "--server.port=0",
                "--server.address=127.0.0.1",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                "--spring.data.redis.host=" + REDIS.getHost(),
                "--spring.data.redis.port=" + REDIS.getMappedPort(6379),
                "--app.jwt.secret=test-only-secret-that-is-at-least-32-bytes-long",
                "--app.webhook.scheduler-interval-ms=3600000");
        secondApi = new ApiClient("http://127.0.0.1:"
                + second.getEnvironment().getProperty("local.server.port"));
    }

    @AfterAll
    static void stopSecondInstance() {
        second.close();
    }

    @RepeatedTest(5)
    void oneHundredConcurrentRequestsSplitAcrossTwoInstancesHaveOneOutcome() {
        var merchant = api.newMerchant();
        String key = UUID.randomUUID().toString();
        var next = new AtomicInteger();

        var responses = concurrently(100,
                () -> (next.getAndIncrement() % 2 == 0 ? api : secondApi).pay(merchant, 1_000, key));
        var fromFirst = api.pay(merchant, 1_000, key);
        var fromSecond = secondApi.pay(merchant, 1_000, key);

        assertThat(responses).extracting(ApiClient.Response::status).containsOnly(201, 409);
        assertThat(responses.stream().filter(r -> r.status() == 201).map(ApiClient.Response::id))
                .containsOnly(fromFirst.id());
        assertThat(fromSecond.id()).isEqualTo(fromFirst.id());
        assertThat(paymentRows(merchant)).isEqualTo(1);
        assertThat(ledgerRows(merchant)).isEqualTo(2);
    }
}
