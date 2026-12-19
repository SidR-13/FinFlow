package com.finflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.finflow.support.IntegrationTest;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Proves the harness works end to end: HTTP, API key auth, PostgreSQL and Redis. */
class SmokeTest extends IntegrationTest {

  @Test
  void paymentMadeWithAnApiKeyWritesOnePaymentAndTwoLedgerRows() {
    var merchant = api.newMerchant();
    var apiKey = Map.of("X-API-Key", api.newApiKey(merchant));

    var response = api.pay(apiKey, 1_000, UUID.randomUUID().toString());

    assertThat(response.status()).isEqualTo(201);
    assertThat(response.body().get("status").asText()).isEqualTo("SUCCEEDED");
    assertThat(paymentRows(merchant)).isEqualTo(1);
    assertThat(ledgerRows(merchant)).isEqualTo(2);
  }
}
