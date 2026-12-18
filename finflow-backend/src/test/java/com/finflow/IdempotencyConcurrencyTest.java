package com.finflow;

import com.finflow.support.ApiClient;
import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.RepeatedTest;

import java.util.UUID;

import static com.finflow.support.ApiClient.concurrently;
import static java.util.stream.Collectors.counting;
import static java.util.stream.Collectors.groupingBy;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * C1: 100 simultaneous identical requests produce one payment. Each caller gets either that
 * payment or 409 (in flight, retry), and a retry afterwards returns that payment.
 */
class IdempotencyConcurrencyTest extends IntegrationTest {

    @RepeatedTest(20)
    void oneHundredConcurrentRequestsHaveOneOutcome() {
        var merchant = api.newMerchant();
        String key = UUID.randomUUID().toString();

        var responses = concurrently(100, () -> api.pay(merchant, 1_000, key));
        var retry = api.pay(merchant, 1_000, key);

        // How many duplicates see 409 depends on timing: if the first request finishes before they
        // arrive, all are replays. IdempotencyCommitTest forces the 409.
        System.out.println("statuses=" + responses.stream()
                .collect(groupingBy(ApiClient.Response::status, counting())));
        assertThat(responses).extracting(ApiClient.Response::status).contains(201).isSubsetOf(201, 409);
        assertThat(retry.status()).isEqualTo(201);
        assertThat(responses.stream().filter(r -> r.status() == 201).map(ApiClient.Response::id))
                .containsOnly(retry.id());
        assertThat(paymentRows(merchant)).isEqualTo(1);
        assertThat(ledgerRows(merchant)).isEqualTo(2);
    }
}
