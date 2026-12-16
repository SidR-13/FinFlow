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
import java.nio.charset.StandardCharsets;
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
