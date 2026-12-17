package com.finflow;

import com.finflow.service.WebhookRetryScheduler;
import com.finflow.support.ApiClient;
import com.finflow.support.IntegrationTest;
import com.finflow.support.WebhookReceiver;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C4 across instances: one due event is sent once, although two applications share the database.
 * Both run in one JVM.
 */
// A context of its own, so that no other class's instance is involved.
@TestPropertySource(properties = "spring.application.name=webhook-double-delivery-test")
// @BeforeAll must run after this test's own context has emptied the database (docs/audit/d41).
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WebhookDoubleDeliveryTest extends IntegrationTest {

    private static ConfigurableApplicationContext second;

    @Autowired
    private WebhookRetryScheduler firstScheduler;

    private WebhookReceiver receiver;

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
    }

    @AfterAll
    void stopSecondInstance() {
        second.close();
    }

    // Per test, not a field initialiser: with PER_CLASS one test instance is shared by all the tests.
    @BeforeEach
    void startReceiver() {
        receiver = new WebhookReceiver();
    }

    @AfterEach
    void stopReceiver() {
        receiver.close();
    }

    @Test
    void twoInstancesDeliverOneEventOnce() throws Exception {
        var merchant = merchantWithWebhook();
        var payment = api.pay(merchant, 1_000, UUID.randomUUID().toString());
        CountDownLatch answer = receiver.holdResponses();

        var first = CompletableFuture.runAsync(firstScheduler::processDueEvents);
        awaitDeliveries(1);
        var other = CompletableFuture.runAsync(second.getBean(WebhookRetryScheduler.class)::processDueEvents);
        awaitDoneOrDeliveries(other, 2);
        answer.countDown();
        CompletableFuture.allOf(first, other).get(10, TimeUnit.SECONDS);

        assertThat(receiver.deliveries()).hasSize(1);
        assertThat(status(payment.id())).isEqualTo("DELIVERED");
    }

    @Test
    void manualRetryDoesNotResendAnEventBeingDelivered() throws Exception {
        var merchant = merchantWithWebhook();
        var payment = api.pay(merchant, 1_000, UUID.randomUUID().toString());
        UUID eventId = jdbc.queryForObject("SELECT id FROM webhook_events WHERE payment_id = ?",
                UUID.class, payment.id());
        CountDownLatch answer = receiver.holdResponses();

        var scheduled = CompletableFuture.runAsync(firstScheduler::processDueEvents);
        awaitDeliveries(1);
        var manual = CompletableFuture.supplyAsync(
                () -> api.post("/api/v1/webhooks/events/" + eventId + "/retry", merchant.auth(), Map.of()));
        awaitDoneOrDeliveries(manual, 2);
        answer.countDown();
        scheduled.get(10, TimeUnit.SECONDS);

        assertThat(manual.get(10, TimeUnit.SECONDS).status()).isEqualTo(200);
        assertThat(receiver.deliveries()).hasSize(1);
        assertThat(status(payment.id())).isEqualTo("DELIVERED");
    }

    @Test
    void anAbandonedClaimIsTakenOverOnceItsLeaseHasPassed() {
        var merchant = merchantWithWebhook();
        var payment = api.pay(merchant, 1_000, UUID.randomUUID().toString());
        // As left by an instance that died between claiming and saving the outcome.
        jdbc.update("UPDATE webhook_events SET claimed_until = now() + interval '30 seconds' WHERE payment_id = ?",
                payment.id());

        firstScheduler.processDueEvents();
        assertThat(receiver.deliveries()).isEmpty();

        jdbc.update("UPDATE webhook_events SET claimed_until = now() - interval '1 second' WHERE payment_id = ?",
                payment.id());
        firstScheduler.processDueEvents();

        assertThat(receiver.deliveries()).hasSize(1);
        assertThat(status(payment.id())).isEqualTo("DELIVERED");
    }

    private ApiClient.Merchant merchantWithWebhook() {
        var merchant = api.newMerchant();
        var response = api.post("/api/v1/webhooks/config", merchant.auth(),
                Map.of("webhookUrl", receiver.url(), "webhookSecret", "test-webhook-secret-0123456789"));
        assertThat(response.status()).isEqualTo(200);
        return merchant;
    }

    private void awaitDeliveries(int expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (receiver.deliveries().size() < expected) {
            assertThat(System.currentTimeMillis()).as("delivery never arrived").isLessThan(deadline);
            Thread.sleep(10);
        }
    }

    /** Waits until the second sender has either finished or sent the event again. */
    private void awaitDoneOrDeliveries(CompletableFuture<?> sender, int duplicate) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 4_000;
        while (!sender.isDone() && receiver.deliveries().size() < duplicate) {
            assertThat(System.currentTimeMillis()).as("second sender is stuck").isLessThan(deadline);
            Thread.sleep(10);
        }
    }

    private String status(UUID paymentId) {
        return jdbc.queryForObject("SELECT status::text FROM webhook_events WHERE payment_id = ?",
                String.class, paymentId);
    }
}
