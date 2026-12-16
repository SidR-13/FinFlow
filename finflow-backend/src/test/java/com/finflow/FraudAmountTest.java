package com.finflow;

import com.finflow.support.ApiClient;
import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** C3: amount rules at their boundaries, with the default thresholds. */
class FraudAmountTest extends IntegrationTest {

    private ApiClient.Response payOnce(long cents) {
        return api.pay(api.newMerchant(), cents, UUID.randomUUID().toString());
    }

    @Test
    void oneCentBelowTheFlagThresholdIsNotFlagged() {
        var response = payOnce(999_999);

        assertThat(response.body().get("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(response.body().get("fraudFlags")).isEmpty();
    }

    @Test
    void exactlyTheFlagThresholdIsFlaggedAndAllowed() {
        var response = payOnce(1_000_000);

        assertThat(response.body().get("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(response.body().get("fraudFlags").toString()).isEqualTo("[\"HIGH_AMOUNT\"]");
    }

    @Test
    void oneCentBelowTheRejectThresholdIsAllowed() {
        var response = payOnce(4_999_999);

        assertThat(response.body().get("status").asText()).isEqualTo("SUCCEEDED");
    }

    @Test
    void exactlyTheRejectThresholdIsBlockedWithNoLedgerEntryOrWebhook() {
        var response = payOnce(5_000_000);

        assertThat(response.body().get("status").asText()).isEqualTo("FAILED");
        assertThat(response.body().get("fraudScore").asInt()).isGreaterThanOrEqualTo(80);
        assertThat(count("SELECT COUNT(*) FROM ledger_entries WHERE payment_id = ?", response.id())).isZero();
        assertThat(count("SELECT COUNT(*) FROM webhook_events WHERE payment_id = ?", response.id())).isZero();
    }
}
