package com.finflow;

import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** A client that leaves the live-metrics stream must not make the server log errors. */
@ExtendWith(OutputCaptureExtension.class)
class MetricsStreamTest extends IntegrationTest {

    @Test
    void closingTheStreamLogsNoError(CapturedOutput output) throws Exception {
        var merchant = api.newMerchant();
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/metrics/stream"));
        merchant.auth().forEach(request::header);

        try (HttpClient http = HttpClient.newHttpClient()) {
            var response = http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
            assertThat(response.statusCode()).isEqualTo(200);
            try (InputStream body = response.body()) {
                assertThat(body.read()).as("first event").isNotEqualTo(-1);
            }
            http.shutdownNow();
        }
        // The server notices on a later push (every 5 s) and then finishes the async request.
        Thread.sleep(16_000);

        assertThat(output)
                .doesNotContain("AuthorizationDeniedException")
                .doesNotContain("Failure in @ExceptionHandler");
    }
}
