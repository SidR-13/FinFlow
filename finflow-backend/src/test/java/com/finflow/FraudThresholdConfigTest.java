package com.finflow;

import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** C3: both amount thresholds come from configuration. */
@TestPropertySource(properties = {"app.fraud.flag-amount-cents=1000", "app.fraud.reject-amount-cents=2000"})
class FraudThresholdConfigTest extends IntegrationTest {

    @Test
    void configuredThresholdsReplaceTheDefaults() {
        var merchant = api.newMerchant();

        var flagged = api.pay(merchant, 1_000, UUID.randomUUID().toString());
        var blocked = api.pay(merchant, 2_000, UUID.randomUUID().toString());

        assertThat(flagged.body().get("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(flagged.body().get("fraudFlags").toString()).isEqualTo("[\"HIGH_AMOUNT\"]");
        assertThat(blocked.body().get("status").asText()).isEqualTo("FAILED");
    }
}
