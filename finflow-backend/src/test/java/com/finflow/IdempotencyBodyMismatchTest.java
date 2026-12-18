package com.finflow;

import com.finflow.support.ApiClient;
import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** C1: a key identifies one request. Reusing it with a different body is rejected. */
class IdempotencyBodyMismatchTest extends IntegrationTest {

    @Autowired
    private StringRedisTemplate redis;

    private static final Map<String, Object> ORIGINAL = Map.of(
            "amount", 1_000, "currency", "USD", "description", "order 1", "metadata", "{\"order\": 1}");

    private ApiClient.Response send(ApiClient.Merchant merchant, String key, Map<String, Object> body) {
        var headers = new HashMap<>(merchant.auth());
        headers.put("Idempotency-Key", key);
        return api.post("/api/v1/payments", headers, body);
    }

    private static Map<String, Object> changed(String field, Object value) {
        var body = new HashMap<>(ORIGINAL);
        body.put(field, value);
        return body;
    }

    @Test
    void anyChangedFieldIsRejectedWith422AndCreatesNothing() {
        var merchant = api.newMerchant();
        String key = UUID.randomUUID().toString();
        var original = send(merchant, key, ORIGINAL);

        var withoutDescription = new HashMap<>(ORIGINAL);
        withoutDescription.remove("description");
        for (var body : List.of(changed("amount", 999), changed("currency", "EUR"),
                changed("description", "order 2"), changed("metadata", "{\"order\": 2}"), withoutDescription)) {
            var response = send(merchant, key, body);

            assertThat(response.status()).as(body.toString()).isEqualTo(422);
            assertThat(response.body().get("error").asText()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
            assertThat(response.body().get("message").asText()).contains(key).contains("different request body");
        }
        assertThat(send(merchant, key, ORIGINAL).id()).isEqualTo(original.id());
        assertThat(paymentRows(merchant)).isEqualTo(1);
        assertThat(ledgerRows(merchant)).isEqualTo(2);
    }

    @Test
    void theCheckDoesNotDependOnTheRedisCache() {
        var merchant = api.newMerchant();
        String key = UUID.randomUUID().toString();
        send(merchant, key, ORIGINAL);
        redis.delete("idempotency:" + merchant.id() + ":" + key);

        assertThat(send(merchant, key, changed("amount", 999)).status()).isEqualTo(422);
    }

    @Test
    void paymentsStoredBeforeTheFingerprintExistedStillReplay() {
        var merchant = api.newMerchant();
        String key = UUID.randomUUID().toString();
        var original = send(merchant, key, ORIGINAL);
        jdbc.update("UPDATE payments SET request_hash = NULL WHERE id = ?", original.id());

        var replay = send(merchant, key, changed("amount", 999));

        assertThat(replay.status()).isEqualTo(201);
        assertThat(replay.id()).isEqualTo(original.id());
    }
}
