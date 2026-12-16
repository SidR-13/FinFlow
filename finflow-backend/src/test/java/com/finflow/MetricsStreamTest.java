package com.finflow;

import com.finflow.support.IntegrationTest;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** The live-metrics stream: who may hold it open, and that leaving it is not logged as an error. */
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

    @Test
    void aRequestWithoutATokenIsRejected() throws Exception {
        assertRejected(Map.of());
        assertRejected(Map.of("Authorization", "Bearer not-a-token"));
    }

    @Test
    void anExpiredTokenCannotOpenTheStream() throws Exception {
        var merchant = api.newMerchant();

        assertRejected(Map.of("Authorization", "Bearer " + token(merchant.id(), Duration.ofSeconds(-1))));
    }

    @Test
    void theStreamEndsWhenItsTokenExpires() throws Exception {
        var merchant = api.newMerchant();
        var expiresSoon = Map.of("Authorization", "Bearer " + token(merchant.id(), Duration.ofSeconds(8)));

        try (HttpClient http = HttpClient.newHttpClient()) {
            var response = http.send(stream(expiresSoon), HttpResponse.BodyHandlers.ofInputStream());
            assertThat(response.statusCode()).isEqualTo(200);
            try (InputStream body = response.body()) {
                // Reading to the end only returns once the server has closed the stream.
                var sent = CompletableFuture.supplyAsync(() -> {
                    try {
                        return new String(body.readAllBytes(), StandardCharsets.UTF_8);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
                assertThat(sent.get(15, TimeUnit.SECONDS)).contains("event:metrics");
            } finally {
                http.shutdownNow();
            }
        }
    }

    private HttpRequest stream(Map<String, String> headers) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/metrics/stream"))
                .timeout(Duration.ofSeconds(20));
        headers.forEach(request::header);
        return request.build();
    }

    private void assertRejected(Map<String, String> headers) throws Exception {
        try (HttpClient http = HttpClient.newHttpClient()) {
            var response = http.send(stream(headers), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isIn(401, 403);
            assertThat(response.body()).doesNotContain("totalVolumeCents");
        }
    }

    /** Signed with the test server's secret, like a real login token. */
    private static String token(UUID merchantId, Duration validFor) {
        return Jwts.builder()
                .subject(merchantId.toString())
                .expiration(Date.from(Instant.now().plus(validFor)))
                .signWith(Keys.hmacShaKeyFor(
                        "test-only-secret-that-is-at-least-32-bytes-long".getBytes(StandardCharsets.UTF_8)))
                .compact();
    }
}
