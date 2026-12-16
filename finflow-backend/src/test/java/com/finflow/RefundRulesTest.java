package com.finflow;

import com.finflow.support.ApiClient;
import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** C6: the refund limits, outside of any race. */
class RefundRulesTest extends IntegrationTest {

    @Test
    void cannotRefundMoreThanWhatIsLeft() {
        var merchant = api.newMerchant();
        UUID payment = api.pay(merchant, 5_000, UUID.randomUUID().toString()).id();

        assertThat(api.refund(merchant, payment, 5_001).status()).isEqualTo(422);
        assertThat(api.refund(merchant, payment, 3_000).status()).isEqualTo(200);
        assertThat(api.refund(merchant, payment, 2_001).status()).isEqualTo(422);
        assertThat(api.refund(merchant, payment, 2_000).status()).isEqualTo(200);
        assertThat(api.refund(merchant, payment, 1).status()).isEqualTo(422);
        assertThat(count("SELECT SUM(amount) FROM refunds WHERE payment_id = ?", payment)).isEqualTo(5_000);
    }

    @Test
    void cannotRefundAnotherMerchantsPayment() {
        var owner = api.newMerchant();
        UUID payment = api.pay(owner, 5_000, UUID.randomUUID().toString()).id();

        assertThat(api.refund(api.newMerchant(), payment, 5_000).status()).isEqualTo(404);
        assertThat(count("SELECT COUNT(*) FROM refunds WHERE payment_id = ?", payment)).isZero();
    }

    @Test
    void thePaymentReportsWhatIsStillRefundable() {
        var merchant = api.newMerchant();
        UUID payment = api.pay(merchant, 2_500, UUID.randomUUID().toString()).id();
        assertThat(refundable(merchant, payment)).isEqualTo(2_500);

        api.refund(merchant, payment, 1_000);
        assertThat(refundable(merchant, payment)).isEqualTo(1_500);

        api.refund(merchant, payment, 1_500);
        assertThat(refundable(merchant, payment)).isZero();

        UUID blocked = api.pay(merchant, 5_000_000, UUID.randomUUID().toString()).id();
        assertThat(refundable(merchant, blocked)).isZero();
    }

    private long refundable(ApiClient.Merchant merchant, UUID payment) {
        var body = api.get("/api/v1/payments/" + payment, merchant.auth()).body();
        assertThat(body.has("refundableAmount")).as("refundableAmount in the response").isTrue();
        return body.get("refundableAmount").asLong();
    }
}
