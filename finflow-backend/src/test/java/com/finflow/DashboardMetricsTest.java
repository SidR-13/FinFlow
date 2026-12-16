package com.finflow;

import com.finflow.support.ApiClient;
import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the dashboard counts. Total volume is before refunds; a partially refunded payment is still
 * successful; a fully refunded one is counted as refunded.
 */
class DashboardMetricsTest extends IntegrationTest {

    private ApiClient.Merchant merchant;

    private UUID pay(long cents) {
        return api.pay(merchant, cents, UUID.randomUUID().toString()).id();
    }

    @BeforeEach
    void onePaymentOfEachKind() {
        merchant = api.newMerchant();
        pay(1_000);
        api.refund(merchant, pay(2_000), 500);
        api.refund(merchant, pay(3_000), 3_000);
        pay(5_000_000); // blocked
    }

    @Test
    void refundsDoNotReduceTotalVolumeOrDisappearIntoOther() {
        var m = api.get("/api/v1/metrics/overview", merchant.auth()).body();

        assertThat(m.get("totalVolumeCents").asLong()).isEqualTo(6_000);
        assertThat(m.get("successfulPayments").asLong()).isEqualTo(2);
        assertThat(m.get("failedPayments").asLong()).isEqualTo(1);
        assertThat(m.get("totalPayments").asLong()).isEqualTo(4);
        assertThat(m.path("refundedPayments").asLong(-1)).isEqualTo(1);
        assertThat(m.path("refundedCents").asLong(-1)).isEqualTo(3_500);
    }

    /** A refund does not mean the attempt failed: 3 of the 4 attempts succeeded. */
    @Test
    void refundedPaymentsCountAsSuccessfulAttempts() {
        var m = api.get("/api/v1/metrics/overview", merchant.auth()).body();

        assertThat(m.get("successRate").asDouble()).isEqualTo(76.0);
    }

    /** The "Successful" card links to this list, so the two must agree. */
    @Test
    void theStatusFilterAcceptsSeveralStatuses() {
        var page = api.get("/api/v1/payments?status=SUCCEEDED,PARTIALLY_REFUNDED", merchant.auth());

        assertThat(page.status()).isEqualTo(200);
        assertThat(page.body().get("totalElements").asLong()).isEqualTo(2);
    }
}
