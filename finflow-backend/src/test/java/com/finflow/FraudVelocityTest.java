package com.finflow;

import com.finflow.support.ApiClient;
import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.finflow.support.ApiClient.concurrently;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * C3 velocity rule. $10,000 scores 30. With 5 to 9 recent payments that becomes 65 (allowed);
 * with 10 or more it is 85 (rejected). So exactly 10 such payments per minute can succeed.
 */
class FraudVelocityTest extends IntegrationTest {

    private static final long FLAGGED_AMOUNT = 1_000_000;

    private ApiClient.Response payNew(ApiClient.Merchant merchant, long cents) {
        return api.pay(merchant, cents, UUID.randomUUID().toString());
    }

    private static String status(ApiClient.Response r) {
        return r.body().get("status").asText();
    }

    @Test
    void aBurstWithinSixtySecondsIsBlocked() {
        var merchant = api.newMerchant();
        for (int i = 0; i < 10; i++) {
            assertThat(status(payNew(merchant, FLAGGED_AMOUNT))).isEqualTo("SUCCEEDED");
        }

        assertThat(status(payNew(merchant, FLAGGED_AMOUNT))).isEqualTo("FAILED");
    }

    @Test
    void velocityAloneFlagsButDoesNotBlock() {
        var merchant = api.newMerchant();
        for (int i = 0; i < 12; i++) {
            payNew(merchant, 1_000);
        }

        var next = payNew(merchant, 1_000);

        assertThat(status(next)).isEqualTo("SUCCEEDED");
        assertThat(next.body().get("fraudFlags").toString()).contains("VELOCITY_EXCEEDED", "VELOCITY_VERY_HIGH");
    }

    @Test
    void theSameCountSpreadOverALongerPeriodIsAllowed() {
        var merchant = api.newMerchant();
        for (int i = 0; i < 10; i++) {
            payNew(merchant, FLAGGED_AMOUNT);
        }
        // Age the earlier payments instead of sleeping for a minute.
        jdbc.update("UPDATE payments SET created_at = created_at - INTERVAL '61 seconds' WHERE merchant_id = ?",
                merchant.id());

        var later = payNew(merchant, FLAGGED_AMOUNT);

        assertThat(status(later)).isEqualTo("SUCCEEDED");
        assertThat(later.body().get("fraudFlags").toString()).doesNotContain("VELOCITY");
    }

    @RepeatedTest(5)
    void simultaneousPaymentsCannotSlipPastTheRule() {
        var merchant = api.newMerchant();

        var responses = concurrently(30, () -> payNew(merchant, FLAGGED_AMOUNT));

        assertThat(responses).extracting(ApiClient.Response::status).containsOnly(201);
        assertThat(responses.stream().filter(r -> status(r).equals("SUCCEEDED"))).hasSize(10);
        assertThat(responses.stream()
                .filter(r -> !r.body().get("fraudFlags").toString().contains("VELOCITY"))).hasSize(5);
        assertThat(ledgerRows(merchant)).isEqualTo(20);
    }
}
