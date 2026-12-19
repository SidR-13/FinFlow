package com.finflow;

import static com.finflow.support.ApiClient.concurrently;
import static org.assertj.core.api.Assertions.assertThat;

import com.finflow.support.ApiClient;
import com.finflow.support.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.RepeatedTest;

/** C6: a payment can never be refunded for more than it was charged. */
class RefundConcurrencyTest extends IntegrationTest {

  @RepeatedTest(3)
  void concurrentFullRefundsRefundThePaymentExactlyOnce() {
    var merchant = api.newMerchant();
    UUID paymentId = api.pay(merchant, 5_000, UUID.randomUUID().toString()).id();

    var responses = concurrently(20, () -> api.refund(merchant, paymentId, 5_000));

    assertThat(responses)
        .extracting(ApiClient.Response::status)
        .containsOnly(200, 422)
        .containsOnlyOnce(200);
    assertRefunded(paymentId, 5_000, 1);
  }

  @RepeatedTest(3)
  void concurrentPartialRefundsStopAtTheAmountCharged() {
    var merchant = api.newMerchant();
    UUID paymentId = api.pay(merchant, 5_000, UUID.randomUUID().toString()).id();

    var responses = concurrently(20, () -> api.refund(merchant, paymentId, 1_000));

    assertThat(responses.stream().filter(r -> r.status() == 200)).hasSize(5);
    assertThat(responses.stream().filter(r -> r.status() == 422)).hasSize(15);
    assertRefunded(paymentId, 5_000, 5);
  }

  private void assertRefunded(UUID paymentId, long cents, long refunds) {
    assertThat(
            count("SELECT COALESCE(SUM(amount), 0) FROM refunds WHERE payment_id = ?", paymentId))
        .isEqualTo(cents);
    assertThat(count("SELECT COUNT(*) FROM refunds WHERE payment_id = ?", paymentId))
        .isEqualTo(refunds);
    assertThat(
            count(
                "SELECT COALESCE(SUM(amount), 0) FROM ledger_entries "
                    + "WHERE payment_id = ? AND account_type = 'REFUND'",
                paymentId))
        .isEqualTo(cents);
    assertThat(
            jdbc.queryForObject(
                "SELECT status::text FROM payments WHERE id = ?", String.class, paymentId))
        .isEqualTo("REFUNDED");
  }
}
