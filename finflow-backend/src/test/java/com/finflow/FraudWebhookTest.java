package com.finflow;

import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** C3 and C4: a blocked payment leaves no ledger entry and sends no webhook. */
class FraudWebhookTest extends IntegrationTest {

    @Test
    void blockedPaymentWritesNoLedgerEntryAndQueuesNoWebhook() {
        var merchant = api.newMerchant();
        // Five small payments, then a very large one: high amount plus velocity is rejected.
        for (int i = 0; i < 5; i++) {
            api.pay(merchant, 1_000, UUID.randomUUID().toString());
        }

        var blocked = api.pay(merchant, 6_000_000, UUID.randomUUID().toString());

        assertThat(blocked.body().get("status").asText()).isEqualTo("FAILED");
        assertThat(count("SELECT COUNT(*) FROM ledger_entries WHERE payment_id = ?", blocked.id())).isZero();
        assertThat(count("SELECT COUNT(*) FROM webhook_events WHERE payment_id = ?", blocked.id())).isZero();
    }
}
