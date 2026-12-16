package com.finflow;

import com.finflow.service.LedgerService;
import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** C2: failed payments leave nothing in the ledger, and the ledger balances. */
class LedgerIntegrityTest extends IntegrationTest {

    @Autowired
    private LedgerService ledgerService;

    @AfterEach
    void removeInjectedFailures() {
        jdbc.execute("ALTER TABLE ledger_entries DROP CONSTRAINT IF EXISTS test_fail_credit");
        jdbc.execute("ALTER TABLE webhook_events DROP CONSTRAINT IF EXISTS test_fail_webhook");
    }

    @Test
    void failureOnTheSecondLedgerRowLeavesNoRowsAtAll() {
        var merchant = api.newMerchant();
        jdbc.execute("ALTER TABLE ledger_entries ADD CONSTRAINT test_fail_credit "
                + "CHECK (NOT (entry_type = 'CREDIT' AND amount = 3131))");

        assertThat(api.pay(merchant, 3_131, UUID.randomUUID().toString()).status()).isEqualTo(500);

        assertThat(paymentRows(merchant)).isZero();
        assertThat(ledgerRows(merchant)).isZero();
    }

    @Test
    void failureAfterTheLedgerWriteRollsTheLedgerBack() {
        var merchant = api.newMerchant();
        jdbc.execute("ALTER TABLE webhook_events ADD CONSTRAINT test_fail_webhook "
                + "CHECK (merchant_id <> '" + merchant.id() + "')");

        assertThat(api.pay(merchant, 1_000, UUID.randomUUID().toString()).status()).isEqualTo(500);

        assertThat(paymentRows(merchant)).isZero();
        assertThat(ledgerRows(merchant)).isZero();
    }

    @Test
    void ledgerWritesOutsideATransactionAreRejected() {
        UUID anyPayment = UUID.randomUUID();
        long before = count("SELECT COUNT(*) FROM ledger_entries");

        assertThatThrownBy(() -> ledgerService.recordPayment(anyPayment, 1_000, "USD"))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> ledgerService.recordRefund(anyPayment, 1_000, "USD"))
                .isInstanceOf(IllegalTransactionStateException.class);

        assertThat(count("SELECT COUNT(*) FROM ledger_entries")).isEqualTo(before);
    }

    @Test
    void everyPaymentHasEqualDebitsAndCreditsAndOnlyCompletedOnesHaveEntries() {
        var merchant = api.newMerchant();
        var paid = api.pay(merchant, 5_000, UUID.randomUUID().toString()).id();
        var refunded = api.pay(merchant, 7_000, UUID.randomUUID().toString()).id();
        var blocked = api.pay(merchant, 5_000_000, UUID.randomUUID().toString()).id();
        api.refund(merchant, paid, 1_000);
        api.refund(merchant, refunded, 7_000);

        assertThat(count("SELECT COUNT(*) FROM (SELECT payment_id FROM ledger_entries GROUP BY payment_id "
                + "HAVING SUM(CASE WHEN entry_type = 'DEBIT' THEN amount ELSE -amount END) <> 0) unbalanced"))
                .isZero();
        assertThat(count("SELECT COUNT(*) FROM payments p WHERE p.merchant_id = ? AND p.status <> 'FAILED' "
                + "AND NOT EXISTS (SELECT 1 FROM ledger_entries l WHERE l.payment_id = p.id)", merchant.id()))
                .isZero();
        assertThat(count("SELECT COUNT(*) FROM ledger_entries WHERE payment_id = ?", blocked)).isZero();
        assertThat(ledgerRows(merchant)).isEqualTo(8);
    }
}
