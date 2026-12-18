package com.finflow;

import com.finflow.support.ApiClient;
import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.finflow.support.ApiClient.concurrently;
import static org.assertj.core.api.Assertions.assertThat;

/** C7: the balance equals money charged minus money refunded, as recorded in the ledger. */
class RefundBalanceTest extends IntegrationTest {

    private long balance(ApiClient.Merchant merchant) {
        return api.get("/api/v1/ledger/balance", merchant.auth()).body().get("balanceCents").asLong();
    }

    private UUID charge(ApiClient.Merchant merchant, long cents) {
        return api.pay(merchant, cents, UUID.randomUUID().toString()).id();
    }

    @Test
    void fullRefundBringsTheBalanceBackToZero() {
        var merchant = api.newMerchant();
        UUID payment = charge(merchant, 5_000);

        assertThat(api.refund(merchant, payment, 5_000).status()).isEqualTo(200);

        assertThat(balance(merchant)).isZero();
    }

    @Test
    void partialRefundsReduceTheBalanceAndTheDashboardAgrees() {
        var merchant = api.newMerchant();
        UUID first = charge(merchant, 5_000);
        charge(merchant, 2_000);

        api.refund(merchant, first, 1_000);
        api.refund(merchant, first, 500);

        assertThat(balance(merchant)).isEqualTo(5_500);
        assertThat(api.get("/api/v1/metrics/overview", merchant.auth()).body().get("balanceCents").asLong())
                .isEqualTo(5_500);
    }

    @Test
    void balanceMatchesTheLedgerAfterConcurrentRefunds() {
        var merchant = api.newMerchant();
        UUID payment = charge(merchant, 5_000);

        concurrently(20, () -> api.refund(merchant, payment, 1_000));

        assertThat(balance(merchant)).isZero();
        assertThat(count("SELECT COALESCE(SUM(amount), 0) FROM refunds WHERE payment_id = ?", payment))
                .isEqualTo(5_000);
    }
}
