package com.finflow;

import com.finflow.support.ApiClient;
import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D44: one merchant whose payments are stuck on the velocity lock must not take the connection
 * pool away from everyone else. The test holds merchant A's lock from its own database session.
 */
@TestPropertySource(properties = "app.payments.lock-wait=5s")
class MerchantFloodTest extends IntegrationTest {

    private final ExecutorService clients = Executors.newFixedThreadPool(32);
    private Connection gate;

    @BeforeEach
    void openGateConnection() throws SQLException {
        gate = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    @AfterEach
    void releaseGate() throws SQLException {
        gate.close();
        clients.shutdownNow();
    }

    private void lockVelocityOf(ApiClient.Merchant merchant) throws SQLException {
        try (PreparedStatement lock = gate.prepareStatement(
                "SELECT pg_advisory_lock(hashtextextended(CAST(? AS text), 0))")) {
            lock.setString(1, merchant.id().toString());
            lock.execute();
        }
    }

    private CompletableFuture<ApiClient.Response> payAsync(ApiClient.Merchant merchant) {
        return CompletableFuture.supplyAsync(
                () -> api.pay(merchant, 1_000, UUID.randomUUID().toString()), clients);
    }

    @Test
    void floodingOneMerchantDoesNotSlowAnotherDown() throws Exception {
        var stuck = api.newMerchant();
        var other = api.newMerchant();
        lockVelocityOf(stuck);

        List<CompletableFuture<ApiClient.Response>> flood = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            flood.add(payAsync(stuck));
        }
        awaitLockWaiters(3);

        // Well under the 5 s the stuck requests hold their connections.
        for (int i = 0; i < 5; i++) {
            var response = CompletableFuture.supplyAsync(
                    () -> api.pay(other, 1_000, UUID.randomUUID().toString())).get(2, TimeUnit.SECONDS);
            assertThat(response.status()).isEqualTo(201);
        }
        assertThat(lockWaiters()).isEqualTo(3);

        for (var request : flood) {
            var response = request.get(20, TimeUnit.SECONDS);
            assertThat(response.status()).isEqualTo(429);
            assertThat(response.headers().firstValue("Retry-After")).hasValue("1");
        }
        assertThat(paymentRows(stuck)).isZero();
        assertThat(ledgerRows(stuck)).isZero();
    }

    @Test
    void aPaymentThatGaveUpSucceedsWhenRetriedWithTheSameKey() throws Exception {
        var merchant = api.newMerchant();
        String key = UUID.randomUUID().toString();
        lockVelocityOf(merchant);

        var blocked = api.pay(merchant, 1_000, key);
        assertThat(blocked.status()).isEqualTo(429);
        assertThat(blocked.body().get("error").asText()).isEqualTo("MERCHANT_BUSY");

        gate.close();
        assertThat(api.pay(merchant, 1_000, key).status()).isEqualTo(201);
        assertThat(paymentRows(merchant)).isEqualTo(1);
        assertThat(ledgerRows(merchant)).isEqualTo(2);
    }

    private long lockWaiters() {
        return count("SELECT COUNT(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' "
                + "AND wait_event = 'advisory' AND datname = current_database()");
    }

    private void awaitLockWaiters(long expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (lockWaiters() < expected) {
            assertThat(System.currentTimeMillis()).as("requests never reached the lock").isLessThan(deadline);
            Thread.sleep(10);
        }
    }
}
