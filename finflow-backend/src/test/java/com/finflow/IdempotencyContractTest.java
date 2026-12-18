package com.finflow;

import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** C1: defined behaviour when a key is reused. */
class IdempotencyContractTest extends IntegrationTest {

    @Test
    void retryingAPaymentBlockedByFraudReturnsTheSameFailure() {
        var merchant = api.newMerchant();
        String key = UUID.randomUUID().toString();
        var first = api.pay(merchant, 5_000_000, key);

        var retry = api.pay(merchant, 5_000_000, key);

        assertThat(first.body().get("status").asText()).isEqualTo("FAILED");
        assertThat(retry.id()).isEqualTo(first.id());
        assertThat(retry.body().get("status").asText()).isEqualTo("FAILED");
        assertThat(paymentRows(merchant)).isEqualTo(1);
        assertThat(ledgerRows(merchant)).isZero();
    }

    @Test
    void theSameKeyUsedByTwoMerchantsMakesTwoPayments() {
        var one = api.newMerchant();
        var two = api.newMerchant();
        String key = UUID.randomUUID().toString();

        assertThat(api.pay(one, 1_000, key).id()).isNotEqualTo(api.pay(two, 1_000, key).id());
    }

    /**
     * In the load test (100 identical requests per key, dashboard token) many 201 responses never reached the client.
     * Whatever the cause, a client that did not see the answer sends the same request again. That must return the
     * stored payment, not make a second one.
     */
    @Test
    void sendingAgainAfterTheAnswerWasNeverReceivedReturnsTheSamePayment() {
        var merchant = api.newMerchant(); // dashboard token, no API key
        String key = UUID.randomUUID().toString();
        var lost = api.pay(merchant, 1_000, key); // pretend this response never arrived: it is not used below

        var again = api.pay(merchant, 1_000, key);

        assertThat(lost.status()).isEqualTo(201);
        assertThat(again.id()).isEqualTo(lost.id());
        assertThat(again.body()).isEqualTo(lost.body());
        assertThat(paymentRows(merchant)).isEqualTo(1);
    }
}
