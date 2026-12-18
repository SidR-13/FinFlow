package com.finflow;

import com.finflow.support.ApiClient;
import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.TestPropertySource;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.finflow.support.ApiClient.concurrently;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * C1 across instances: a second application (its own beans, connection pools and port) shares only
 * PostgreSQL and Redis with the first. Both run in one JVM.
 */
// Long lock wait, so the request held open by a test does not give up with 429.
@TestPropertySource(properties = "app.payments.lock-wait=20s")
// So that @BeforeAll runs after this test's own context has loaded and emptied the database. The second
// instance polls webhooks as soon as it starts, which deadlocked with that TRUNCATE (docs/audit/d41).
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MultiInstanceIdempotencyTest extends IntegrationTest {

    private static ConfigurableApplicationContext second;
    private static ApiClient secondApi;

    @BeforeAll
    void startSecondInstance() {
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
    void stopSecondInstance() {
        second.close();
    }

    @Test
    void duplicateSentToTheOtherInstanceWhileTheFirstIsInFlightGets409() throws Exception {
        var merchant = api.newMerchant();
        String key = UUID.randomUUID().toString();

        CompletableFuture<ApiClient.Response> first;
        // Holding the merchant's velocity lock keeps the first request inside its transaction
        // until the duplicate has been answered.
        try (Connection gate = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             PreparedStatement lock = gate.prepareStatement(
                     "SELECT pg_advisory_lock(hashtextextended(CAST(? AS text), 0))")) {
            lock.setString(1, merchant.id().toString());
            lock.execute();
            first = CompletableFuture.supplyAsync(() -> api.pay(merchant, 1_000, key));
            long deadline = System.currentTimeMillis() + 5_000;
            while (count("SELECT COUNT(*) FROM pg_stat_activity "
                    + "WHERE wait_event_type = 'Lock' AND wait_event = 'advisory'") == 0) {
                assertThat(System.currentTimeMillis()).as("first request never started").isLessThan(deadline);
                Thread.sleep(10);
            }

            var duplicate = CompletableFuture.supplyAsync(() -> secondApi.pay(merchant, 1_000, key))
                    .get(10, TimeUnit.SECONDS);

            assertThat(duplicate.status()).isEqualTo(409);
            assertThat(duplicate.headers().firstValue("Retry-After")).hasValue("1");
            assertThat(first).isNotDone();
        }

        assertThat(first.get().status()).isEqualTo(201);
        assertThat(secondApi.pay(merchant, 1_000, key).id()).isEqualTo(first.get().id());
        assertThat(paymentRows(merchant)).isEqualTo(1);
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

        // Whether any duplicate sees 409 depends on timing; the test below forces it.
        assertThat(responses).extracting(ApiClient.Response::status).contains(201).isSubsetOf(201, 409);
        assertThat(responses.stream().filter(r -> r.status() == 201).map(ApiClient.Response::id))
                .containsOnly(fromFirst.id());
        assertThat(fromSecond.id()).isEqualTo(fromFirst.id());
        assertThat(paymentRows(merchant)).isEqualTo(1);
        assertThat(ledgerRows(merchant)).isEqualTo(2);
    }
}
