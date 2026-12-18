package com.finflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.domain.Timestamps;
import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * PostgreSQL keeps microseconds; Java can hold nanoseconds. A response built from the object just saved and a
 * response built from the stored row must show the same time. The clock is fixed to a time with a non-zero
 * nanosecond part, so the difference shows on every machine, not only on Linux where the system clock has one.
 */
class TimestampPrecisionTest extends IntegrationTest {

    private static final Instant WITH_NANOS = Instant.parse("2026-03-01T10:15:30.123456789Z");

    @Autowired
    StringRedisTemplate redis;

    @BeforeEach
    void fixTheClock() {
        Timestamps.useClock(Clock.fixed(WITH_NANOS, ZoneOffset.UTC));
    }

    @AfterEach
    void restoreTheClock() {
        Timestamps.useClock(null);
    }

    @Test
    void aPaymentReplayedFromTheRedisCopyIsByteForByteTheFirstResponse() {
        var merchant = api.newMerchant();
        String key = UUID.randomUUID().toString();

        var first = api.pay(merchant, 1_000, key);
        var replay = api.pay(merchant, 1_000, key);

        assertThat(first.status()).isEqualTo(201);
        assertThat(replay.text()).isEqualTo(first.text());
    }

    @Test
    void aPaymentReplayedFromTheDatabaseIsByteForByteTheFirstResponse() {
        var merchant = api.newMerchant();
        String key = UUID.randomUUID().toString();
        var first = api.pay(merchant, 1_000, key);
        redis.delete(redis.keys("idempotency:*")); // the cached copy is gone; only the database is left

        var replay = api.pay(merchant, 1_000, key);

        assertThat(replay.text()).isEqualTo(first.text());
        assertThat(paymentRows(merchant)).isEqualTo(1);
    }

    @Test
    void aRefundShowsTheTimeThatIsStored() {
        var merchant = api.newMerchant();
        var payment = api.pay(merchant, 5_000, UUID.randomUUID().toString());

        var refund = api.refund(merchant, payment.id(), 1_000);

        Instant stored = jdbc.queryForObject("SELECT created_at FROM refunds WHERE id = ?::uuid",
                Timestamp.class, refund.body().get("id").asText()).toInstant();
        assertThat(refund.status()).isEqualTo(200);
        assertThat(Instant.parse(refund.body().get("createdAt").asText())).isEqualTo(stored);
        // The payment changed state with the refund; what the next read says is what the refund call stored.
        var read = api.get("/api/v1/payments/" + payment.id(), merchant.auth());
        assertThat(read.body().get("createdAt")).isEqualTo(payment.body().get("createdAt"));
    }

    @Test
    void anApiKeyIsShownWithTheSameTimeWhenItIsCreatedAndWhenItIsListed() {
        var merchant = api.newMerchant();
        var created = api.post("/api/v1/keys", merchant.auth(), null);

        var list = api.get("/api/v1/keys", merchant.auth());

        JsonNode listed = null;
        for (JsonNode k : list.body()) {
            if (k.get("id").asText().equals(created.body().get("id").asText())) {
                listed = k;
            }
        }
        assertThat(listed).isNotNull();
        assertThat(listed.get("createdAt")).isEqualTo(created.body().get("createdAt"));
    }

    @Test
    void theWebhookPayloadCarriesTheSameCreatedAtAsALaterReadOfThePayment() throws Exception {
        var merchant = api.newMerchant();
        var payment = api.pay(merchant, 1_000, UUID.randomUUID().toString());

        String payload = jdbc.queryForObject("SELECT payload FROM webhook_events WHERE payment_id = ?::uuid",
                String.class, payment.id().toString());

        JsonNode sent = new ObjectMapper().readTree(payload);
        var read = api.get("/api/v1/payments/" + payment.id(), merchant.auth());
        assertThat(sent.get("created_at").asText()).isEqualTo(read.body().get("createdAt").asText());
    }
}
