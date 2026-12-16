package com.finflow;

import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** C5: API keys. */
class ApiKeyTest extends IntegrationTest {

    private int statusWithKey(String key) {
        return api.get("/api/v1/payments", Map.of("X-API-Key", key)).status();
    }

    @Test
    void onlyABcryptHashAndASixteenCharacterPrefixAreStored() {
        var merchant = api.newMerchant();
        String key = api.newApiKey(merchant);

        var row = jdbc.queryForMap("SELECT key_hash, prefix, row_to_json(k)::text AS everything "
                + "FROM api_keys k WHERE merchant_id = ?", merchant.id());

        assertThat(row.get("prefix")).isEqualTo(key.substring(0, 16));
        assertThat((String) row.get("key_hash")).startsWith("$2");
        assertThat(new BCryptPasswordEncoder().matches(key, (String) row.get("key_hash"))).isTrue();
        assertThat((String) row.get("everything")).doesNotContain(key).doesNotContain(key.substring(16));
    }

    @Test
    void theRightKeyWorksAndAWrongKeyWithTheSamePrefixDoesNot() {
        var merchant = api.newMerchant();
        String key = api.newApiKey(merchant);
        String samePrefix = key.substring(0, 16) + "x".repeat(key.length() - 16);

        assertThat(statusWithKey(key)).isEqualTo(200);
        assertThat(statusWithKey(samePrefix)).isEqualTo(401);
    }

    @Test
    void aRevokedKeyIsRejected() {
        var merchant = api.newMerchant();
        String key = api.newApiKey(merchant);
        var id = jdbc.queryForObject("SELECT id::text FROM api_keys WHERE merchant_id = ?", String.class,
                merchant.id());
        var request = java.net.http.HttpRequest.newBuilder(
                java.net.URI.create("http://localhost:" + port + "/api/v1/keys/" + id)).DELETE();
        merchant.auth().forEach(request::header);

        assertThat(api.send(request).status()).isEqualTo(204);
        assertThat(statusWithKey(key)).isEqualTo(401);
    }

    @Test
    void endpointsRejectMissingOrInvalidCredentials() {
        List<String> paths = List.of("/api/v1/payments", "/api/v1/ledger", "/api/v1/ledger/balance",
                "/api/v1/keys", "/api/v1/webhooks/events", "/api/v1/fraud/alerts", "/api/v1/metrics/overview");
        for (String path : paths) {
            // Currently 403 without credentials and 401 for a bad API key.
            assertThat(api.get(path, Map.of()).status()).as(path).isIn(401, 403);
            assertThat(api.get(path, Map.of("Authorization", "Bearer not-a-token")).status()).as(path).isIn(401, 403);
            assertThat(api.get(path, Map.of("X-API-Key", "pk_live_not_a_real_key_at_all")).status()).as(path)
                    .isIn(401, 403);
        }
        assertThat(api.pay(Map.of(), 1_000, "k").status()).isIn(401, 403);
    }
}
