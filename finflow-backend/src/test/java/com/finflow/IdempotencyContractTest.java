package com.finflow;

import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** C1: defined behaviour when a key is reused. */
class IdempotencyContractTest extends IntegrationTest {

    @Test
    void sameKeyWithADifferentBodyReturnsTheOriginalPaymentAndCreatesNothing() {
        var merchant = api.newMerchant();
        String key = UUID.randomUUID().toString();
        var original = api.pay(merchant, 1_000, key);

        var reused = api.pay(merchant, 999_999, key);

        assertThat(reused.status()).isEqualTo(201);
        assertThat(reused.id()).isEqualTo(original.id());
        assertThat(reused.body().get("amount").asLong()).isEqualTo(1_000);
        assertThat(paymentRows(merchant)).isEqualTo(1);
        assertThat(ledgerRows(merchant)).isEqualTo(2);
    }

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
}
