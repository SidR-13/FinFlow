package com.finflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.finflow.support.IntegrationTest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** C5: API keys. */
class ApiKeyTest extends IntegrationTest {

  private int statusWithKey(String key) {
    return api.get("/api/v1/payments", Map.of("X-API-Key", key)).status();
  }

  @Test
  void onlyABcryptHashAndASixteenCharacterPrefixAreStored() {
    var merchant = api.newMerchant();
    String key = api.newApiKey(merchant);

    var row =
        jdbc.queryForMap(
            "SELECT key_hash, prefix, row_to_json(k)::text AS everything "
                + "FROM api_keys k WHERE merchant_id = ?",
            merchant.id());

    assertThat(row.get("prefix")).isEqualTo(key.substring(0, 16));
    assertThat((String) row.get("key_hash")).startsWith("$2");
    assertThat(new BCryptPasswordEncoder().matches(key, (String) row.get("key_hash"))).isTrue();
    assertThat((String) row.get("everything"))
        .doesNotContain(key)
        .doesNotContain(key.substring(16));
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
    var id =
        jdbc.queryForObject(
            "SELECT id::text FROM api_keys WHERE merchant_id = ?", String.class, merchant.id());
    var request =
        java.net.http.HttpRequest.newBuilder(
                java.net.URI.create("http://127.0.0.1:" + port + "/api/v1/keys/" + id))
            .DELETE();
    merchant.auth().forEach(request::header);

    assertThat(api.send(request).status()).isEqualTo(204);
    assertThat(statusWithKey(key)).isEqualTo(401);
  }

  /**
   * The key has been used (so a cache may hold it) and is then revoked: the very next request must
   * fail.
   */
  @Test
  void aKeyThatWorkedIsRejectedAtOnceWhenItIsRevoked() {
    var merchant = api.newMerchant();
    String key = api.newApiKey(merchant);
    var id =
        jdbc.queryForObject(
            "SELECT id::text FROM api_keys WHERE merchant_id = ?", String.class, merchant.id());
    assertThat(statusWithKey(key)).isEqualTo(200);
    assertThat(statusWithKey(key)).isEqualTo(200);
    var request =
        java.net.http.HttpRequest.newBuilder(
                java.net.URI.create("http://127.0.0.1:" + port + "/api/v1/keys/" + id))
            .DELETE();
    merchant.auth().forEach(request::header);

    assertThat(api.send(request).status()).isEqualTo(204);

    assertThat(statusWithKey(key)).isEqualTo(401);
    assertThat(api.pay(Map.of("X-API-Key", key), 1_000, "after-revoke").status()).isEqualTo(401);
  }

  /** 401, not 403: it tells a client to sign in again, and the frontend signs out on it. */
  @Test
  void endpointsAnswer401ToMissingExpiredOrInvalidCredentials() {
    var merchant = api.newMerchant();
    var expired =
        Map.of(
            "Authorization",
            "Bearer " + MetricsStreamTest.token(merchant.id(), Duration.ofSeconds(-1)));
    List<String> paths =
        List.of(
            "/api/v1/payments",
            "/api/v1/ledger",
            "/api/v1/ledger/balance",
            "/api/v1/keys",
            "/api/v1/webhooks/events",
            "/api/v1/fraud/alerts",
            "/api/v1/metrics/overview");
    for (String path : paths) {
      assertThat(api.get(path, Map.of()).status()).as("no credentials: " + path).isEqualTo(401);
      assertThat(api.get(path, expired).status()).as("expired token: " + path).isEqualTo(401);
      assertThat(api.get(path, Map.of("Authorization", "Bearer not-a-token")).status())
          .as(path)
          .isEqualTo(401);
      assertThat(api.get(path, Map.of("X-API-Key", "pk_live_not_a_real_key_at_all")).status())
          .as(path)
          .isEqualTo(401);
    }
    assertThat(api.pay(Map.of(), 1_000, "k").status()).isEqualTo(401);
    assertThat(api.pay(expired, 1_000, "k").status()).isEqualTo(401);
  }
}
