package com.finflow;

import com.finflow.service.WebhookRetryScheduler;
import com.finflow.support.ApiClient;
import com.finflow.support.IntegrationTest;
import com.finflow.support.WebhookReceiver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** C4: signed delivery, retry schedule, dead-lettering. */
class WebhookTest extends IntegrationTest {

    private static final String SECRET = "test-webhook-secret-0123456789";

    @Autowired
    private WebhookRetryScheduler scheduler;

    private final WebhookReceiver receiver = new WebhookReceiver();

    @AfterEach
    void stopReceiver() {
        receiver.close();
    }

    private ApiClient.Merchant merchantWithWebhook() {
        var merchant = api.newMerchant();
        var response = api.post("/api/v1/webhooks/config", merchant.auth(),
                Map.of("webhookUrl", receiver.url(), "webhookSecret", SECRET));
        assertThat(response.status()).isEqualTo(200);
        return merchant;
    }

    private static String hmac(byte[] body, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body));
    }

    @Test
    void signatureVerifiesAndFailsIfThePayloadOrSecretDiffers() throws Exception {
        var merchant = merchantWithWebhook();
        var payment = api.pay(merchant, 1_000, UUID.randomUUID().toString());

        scheduler.processDueEvents();

        assertThat(receiver.deliveries()).hasSize(1);
        var delivery = receiver.deliveries().get(0);
        assertThat(delivery.event()).isEqualTo("payment.succeeded");
        assertThat(delivery.text()).contains(payment.id().toString());
        assertThat(delivery.signature()).isEqualTo(hmac(delivery.body(), SECRET));

        byte[] altered = delivery.text().replace("SUCCEEDED", "FAILED").getBytes(StandardCharsets.UTF_8);
        assertThat(altered).isNotEqualTo(delivery.body());
        assertThat(delivery.signature()).isNotEqualTo(hmac(altered, SECRET));
        assertThat(delivery.signature()).isNotEqualTo(hmac(delivery.body(), SECRET + "x"));
    }

    @Test
    void failingEndpointIsRetriedAfter1And5And30And120MinutesThenDeadLettered() {
        var merchant = merchantWithWebhook();
        receiver.respondWith(500);
        var payment = api.pay(merchant, 1_000, UUID.randomUUID().toString());

        List<Long> delays = new ArrayList<>();
        for (int attempt = 1; attempt <= 4; attempt++) {
            scheduler.processDueEvents();
            assertThat(status(payment.id())).isEqualTo("FAILED");
            delays.add(count("SELECT ROUND(EXTRACT(EPOCH FROM (next_retry_at - NOW())) / 60)::bigint "
                    + "FROM webhook_events WHERE payment_id = ?", payment.id()));

            scheduler.processDueEvents(); // not due yet: nothing may be sent
            assertThat(receiver.deliveries()).hasSize(attempt);
            jdbc.update("UPDATE webhook_events SET next_retry_at = NOW() WHERE payment_id = ?", payment.id());
        }
        assertThat(delays).containsExactly(1L, 5L, 30L, 120L);

        scheduler.processDueEvents(); // the fifth and last attempt
        jdbc.update("UPDATE webhook_events SET next_retry_at = NOW() WHERE payment_id = ?", payment.id());
        scheduler.processDueEvents();

        assertThat(receiver.deliveries()).hasSize(5);
        assertThat(status(payment.id())).isEqualTo("DEAD_LETTER");
        var events = api.get("/api/v1/webhooks/events", merchant.auth()).body().get("content");
        assertThat(events).hasSize(1);
        assertThat(events.get(0).get("status").asText()).isEqualTo("DEAD_LETTER");
        assertThat(events.get(0).get("attempts").asInt()).isEqualTo(5);
    }

    @Test
    void everyAttemptForAnEventCarriesTheSameIdAndEventsDiffer() {
        var merchant = merchantWithWebhook();
        receiver.respondWith(500);
        var payment = api.pay(merchant, 1_000, UUID.randomUUID().toString());
        String eventId = jdbc.queryForObject("SELECT id::text FROM webhook_events WHERE payment_id = ?",
                String.class, payment.id());

        scheduler.processDueEvents();
        jdbc.update("UPDATE webhook_events SET next_retry_at = NOW() WHERE payment_id = ?", payment.id());
        scheduler.processDueEvents();
        receiver.respondWith(200);
        api.post("/api/v1/webhooks/events/" + eventId + "/retry", merchant.auth(), Map.of());

        assertThat(receiver.deliveries()).extracting(WebhookReceiver.Delivery::id)
                .containsExactly(eventId, eventId, eventId);

        api.pay(merchant, 1_000, UUID.randomUUID().toString());
        scheduler.processDueEvents();

        assertThat(receiver.deliveries().get(3).id()).isNotBlank().isNotEqualTo(eventId);
    }

    /** Each read gets data well inside the read timeout, but the answer never finishes arriving. */
    @Test
    void anEndpointThatAnswersSlowlyIsAbandonedWellBeforeTheClaimLapses() throws Exception {
        var merchant = api.newMerchant();
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            var trickle = new Thread(() -> {
                try (var socket = server.accept()) {
                    var out = socket.getOutputStream();
                    out.write("HTTP/1.1 200 OK\r\n".getBytes(StandardCharsets.US_ASCII));
                    for (int i = 0; i < 20; i++) {
                        out.write(("X-Slow-" + i + ": 1\r\n").getBytes(StandardCharsets.US_ASCII));
                        out.flush();
                        Thread.sleep(1_000);
                    }
                    out.write("Content-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                } catch (Exception e) {
                    // The sender hung up, which is what the test wants.
                }
            });
            trickle.setDaemon(true);
            trickle.start();
            api.post("/api/v1/webhooks/config", merchant.auth(), Map.of(
                    "webhookUrl", "http://127.0.0.1:" + server.getLocalPort() + "/hook",
                    "webhookSecret", SECRET));
            var payment = api.pay(merchant, 1_000, UUID.randomUUID().toString());

            long start = System.nanoTime();
            scheduler.processDueEvents();
            Duration took = Duration.ofNanos(System.nanoTime() - start);

            assertThat(took).isLessThan(Duration.ofSeconds(8));
            assertThat(status(payment.id())).isEqualTo("FAILED");
        }
    }

    @Test
    void nothingIsSentForABlockedPayment() {
        var merchant = merchantWithWebhook();
        api.pay(merchant, 5_000_000, UUID.randomUUID().toString());

        scheduler.processDueEvents();

        assertThat(receiver.deliveries()).isEmpty();
    }

    @Test
    void nothingIsSentForAPaymentThatFailedToCommit() {
        var merchant = merchantWithWebhook();
        jdbc.execute("ALTER TABLE ledger_entries ADD CONSTRAINT test_reject CHECK (amount <> 4242)");
        try {
            assertThat(api.pay(merchant, 4_242, UUID.randomUUID().toString()).status()).isEqualTo(500);
        } finally {
            jdbc.execute("ALTER TABLE ledger_entries DROP CONSTRAINT test_reject");
        }

        scheduler.processDueEvents();

        assertThat(receiver.deliveries()).isEmpty();
    }

    private String status(UUID paymentId) {
        return jdbc.queryForObject("SELECT status::text FROM webhook_events WHERE payment_id = ?",
                String.class, paymentId);
    }
}
