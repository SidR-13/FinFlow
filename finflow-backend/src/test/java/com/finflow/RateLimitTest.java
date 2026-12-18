package com.finflow;

import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The limit applies per merchant, per clock minute, to payment endpoints used with an API key. */
@TestPropertySource(properties = "app.rate-limit.payments-per-minute=3")
class RateLimitTest extends IntegrationTest {

    @Test
    void requestsOverTheConfiguredLimitGet429() throws InterruptedException {
        var first = api.newMerchant();
        var key = Map.of("X-API-Key", api.newApiKey(first));
        var other = Map.of("X-API-Key", api.newApiKey(api.newMerchant()));
        // Start early in a clock minute so that all requests fall into one window.
        while (Instant.now().getEpochSecond() % 60 > 50) {
            Thread.sleep(500);
        }

        List<Integer> statuses = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            statuses.add(api.get("/api/v1/payments", key).status());
        }

        assertThat(statuses).containsExactly(200, 200, 200, 429, 429);
        assertThat(api.get("/api/v1/payments", other).status()).isEqualTo(200);
    }

    /**
     * Written to find out, and kept to record a known gap, not to approve it: do payment requests sent with a dashboard login token count
     * against the per-minute limit? The statuses are printed so the result can be read from the test output.
     */
    @Test
    void whatHappensToPaymentRequestsSentWithADashboardToken() throws InterruptedException {
        var merchant = api.newMerchant();
        while (Instant.now().getEpochSecond() % 60 > 50) {
            Thread.sleep(500);
        }

        List<Integer> lists = new ArrayList<>();
        List<Integer> creates = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            lists.add(api.get("/api/v1/payments", merchant.auth()).status());
        }
        for (int i = 0; i < 6; i++) {
            creates.add(api.pay(merchant, 1000, "jwt-limit-" + i).status());
        }
        System.out.println("RATE-LIMIT-PROBE limit=3 per minute, dashboard token, 6 list requests: " + lists);
        System.out.println("RATE-LIMIT-PROBE limit=3 per minute, dashboard token, 6 payment creations: " + creates);

        // KNOWN GAP, documented in the README under Known Limitations: the per-minute limit applies to API keys only.
        // This asserts the behaviour as it is. If the limit is ever extended to dashboard tokens, change this test
        // together with that decision.
        assertThat(lists).doesNotContain(429);
        assertThat(creates).doesNotContain(429);
    }
}
