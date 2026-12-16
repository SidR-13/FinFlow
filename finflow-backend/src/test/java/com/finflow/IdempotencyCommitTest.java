package com.finflow;

import com.finflow.support.ApiClient;
import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C1: nothing about an idempotency key may become visible before the payment has committed.
 *
 * Both failure modes depend on what happens during COMMIT, so the tests use a deferred
 * constraint trigger: PostgreSQL runs it inside COMMIT, where it can stall or fail one
 * chosen payment deterministically.
 */
class IdempotencyCommitTest extends IntegrationTest {

    private static final long GATE = 4_242;

    @Autowired
    private StringRedisTemplate redis;

    @AfterEach
    void removeTrigger() {
        jdbc.execute("DROP TRIGGER IF EXISTS test_commit_hook ON payments");
        jdbc.execute("DROP FUNCTION IF EXISTS test_commit_hook()");
    }

    private void onCommitOf(String idempotencyKey, String statement) {
        jdbc.execute("CREATE FUNCTION test_commit_hook() RETURNS trigger LANGUAGE plpgsql AS "
                + "$$ BEGIN " + statement + "; RETURN NULL; END $$");
        jdbc.execute("CREATE CONSTRAINT TRIGGER test_commit_hook AFTER INSERT ON payments "
                + "DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.idempotency_key = '"
                + idempotencyKey + "') EXECUTE FUNCTION test_commit_hook()");
    }

    @Test
    void retryAfterAFailedCommitCreatesThePayment() {
        var merchant = api.newMerchant();
        String key = UUID.randomUUID().toString();
        onCommitOf(key, "RAISE EXCEPTION 'injected commit failure'");

        assertThat(api.pay(merchant, 1_000, key).status()).isEqualTo(500);
        assertThat(paymentRows(merchant)).isZero();
        assertThat(ledgerRows(merchant)).isZero();
        removeTrigger();

        var retry = api.pay(merchant, 1_000, key);

        assertThat(retry.status()).isEqualTo(201);
        assertThat(paymentRows(merchant)).isEqualTo(1);
        assertThat(ledgerRows(merchant)).isEqualTo(2);
    }

    @Test
    void duplicateArrivingDuringCommitIsToldTheRequestIsInFlight() throws Exception {
        var merchant = api.newMerchant();
        String key = UUID.randomUUID().toString();
        onCommitOf(key, "PERFORM pg_advisory_xact_lock(" + GATE + ")");

        CompletableFuture<ApiClient.Response> first;
        // The test holds the gate, so the first request stays inside COMMIT until the duplicate
        // has been answered. Nothing here depends on how fast the machine is.
        try (Connection gate = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             Statement statement = gate.createStatement()) {
            statement.execute("SELECT pg_advisory_lock(" + GATE + ")");
            first = CompletableFuture.supplyAsync(() -> api.pay(merchant, 1_000, key));
            awaitSessionWaiting("wait_event_type = 'Lock' AND wait_event = 'advisory'");

            var duplicate = CompletableFuture.supplyAsync(() -> api.pay(merchant, 1_000, key))
                    .get(10, TimeUnit.SECONDS);

            assertThat(duplicate.status()).isEqualTo(409);
            assertThat(duplicate.headers().firstValue("Retry-After")).hasValue("1");
            assertThat(first).isNotDone();
        } // closing the connection opens the gate

        assertThat(first.get().status()).isEqualTo(201);
        var later = api.pay(merchant, 1_000, key);
        assertThat(later.id()).isEqualTo(first.get().id());
        assertThat(paymentRows(merchant)).isEqualTo(1);
        assertThat(ledgerRows(merchant)).isEqualTo(2);
    }

    @Test
    void duplicateArrivingAfterTheLockExpiredGetsTheOriginalPayment() throws Exception {
        var merchant = api.newMerchant();
        String key = UUID.randomUUID().toString();
        onCommitOf(key, "PERFORM pg_sleep(2)");

        var first = CompletableFuture.supplyAsync(() -> api.pay(merchant, 1_000, key));
        awaitCommitInProgress();
        // Let the 30-second lock expire now, while the first request is still committing.
        String lock = "lock:idempotency:" + merchant.id() + ":" + key;
        assertThat(redis.expire(lock, Duration.ofMillis(1))).isTrue();
        Thread.sleep(20);
        ApiClient.Response duplicate = api.pay(merchant, 1_000, key);

        assertThat(duplicate.status()).isEqualTo(201);
        assertThat(duplicate.id()).isEqualTo(first.get().id());
        assertThat(paymentRows(merchant)).isEqualTo(1);
        assertThat(ledgerRows(merchant)).isEqualTo(2);
    }

    @Test
    void requestWhoseLockExpiredDoesNotReleaseTheNextHoldersLock() throws Exception {
        var merchant = api.newMerchant();
        String key = UUID.randomUUID().toString();
        String lock = "lock:idempotency:" + merchant.id() + ":" + key;
        onCommitOf(key, "PERFORM pg_sleep(2)");

        var first = CompletableFuture.supplyAsync(() -> api.pay(merchant, 1_000, key));
        awaitCommitInProgress();
        assertThat(redis.expire(lock, Duration.ofMillis(1))).isTrue();
        Thread.sleep(20);
        assertThat(redis.opsForValue().setIfAbsent(lock, "second-holder", Duration.ofSeconds(30))).isTrue();

        assertThat(first.get().status()).isEqualTo(201);
        assertThat(redis.opsForValue().get(lock)).isEqualTo("second-holder");
    }

    @Test
    void cacheEntryPointingAtNoPaymentIsIgnored() {
        var merchant = api.newMerchant();
        String key = UUID.randomUUID().toString();
        redis.opsForValue().set("idempotency:" + merchant.id() + ":" + key, UUID.randomUUID().toString());

        var response = api.pay(merchant, 1_000, key);

        assertThat(response.status()).isEqualTo(201);
        assertThat(paymentRows(merchant)).isEqualTo(1);
    }

    private void awaitCommitInProgress() throws InterruptedException {
        awaitSessionWaiting("wait_event = 'PgSleep'");
    }

    private void awaitSessionWaiting(String condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (count("SELECT COUNT(*) FROM pg_stat_activity WHERE " + condition) == 0) {
            assertThat(System.currentTimeMillis()).as("commit never started").isLessThan(deadline);
            Thread.sleep(10);
        }
    }
}
