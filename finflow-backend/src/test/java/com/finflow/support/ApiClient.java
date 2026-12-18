package com.finflow.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Creates merchants, API keys and payments through the public HTTP API. */
public class ApiClient {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private final String baseUrl;

    public ApiClient(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    /** {@code text} is the response body exactly as received. */
    public record Response(int status, JsonNode body, java.net.http.HttpHeaders headers, String text) {
        public UUID id() {
            return UUID.fromString(body.get("id").asText());
        }
    }

    public record Merchant(UUID id, Map<String, String> auth) {}

    public Merchant newMerchant() {
        Response r = post("/api/auth/register", Map.of(), Map.of(
                "name", "Test Merchant",
                "email", UUID.randomUUID() + "@test.example",
                "password", "test-password-123"));
        expect(201, r);
        return new Merchant(UUID.fromString(r.body().get("merchantId").asText()),
                Map.of("Authorization", "Bearer " + r.body().get("token").asText()));
    }

    /** Returns the raw API key, which the server shows only once. */
    public String newApiKey(Merchant merchant) {
        Response r = post("/api/v1/keys", merchant.auth(), null);
        expect(201, r);
        return r.body().get("apiKey").asText();
    }

    public Response pay(Merchant merchant, long amountCents, String idempotencyKey) {
        return pay(merchant.auth(), amountCents, idempotencyKey);
    }

    public Response pay(Map<String, String> auth, long amountCents, String idempotencyKey) {
        var headers = new java.util.HashMap<>(auth);
        headers.put("Idempotency-Key", idempotencyKey);
        return post("/api/v1/payments", headers, Map.of("amount", amountCents, "currency", "USD"));
    }

    public Response refund(Merchant merchant, UUID paymentId, long amountCents) {
        return post("/api/v1/payments/" + paymentId + "/refund", merchant.auth(), Map.of("amount", amountCents));
    }

    public Response get(String path, Map<String, String> headers) {
        return send(request(path, headers).GET());
    }

    public Response post(String path, Map<String, String> headers, Object body) {
        try {
            var publisher = body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body));
            return send(request(path, headers).POST(publisher));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Runs the call on {@code n} threads released at the same moment. */
    public static <T> List<T> concurrently(int n, Callable<T> call) {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            CountDownLatch ready = new CountDownLatch(n);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return call.call();
                }));
            }
            ready.await();
            go.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            pool.shutdownNow();
        }
    }

    private HttpRequest.Builder request(String path, Map<String, String> headers) {
        var builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json");
        headers.forEach(builder::header);
        return builder;
    }

    public Response send(HttpRequest.Builder builder) {
        try {
            HttpResponse<String> r = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            return new Response(r.statusCode(), JSON.readTree(r.body().isEmpty() ? "null" : r.body()), r.headers(), r.body());
        } catch (IOException e) {
            if (e instanceof java.net.http.HttpTimeoutException) {
                System.out.println("DIAG timeout " + builder.build().uri());
                Thread.getAllStackTraces().forEach((t, s) -> {
                    {
                        System.out.println("DIAG thread " + t.getName() + " " + t.getState());
                        java.util.Arrays.stream(s).limit(40).forEach(f -> System.out.println("DIAG    " + f));
                    }
                });
                try {
                    var p = new ProcessBuilder("lsof", "-nP", "-iTCP:" + builder.build().uri().getPort())
                            .inheritIO().redirectOutput(ProcessBuilder.Redirect.PIPE).start();
                    new String(p.getInputStream().readAllBytes()).lines().forEach(l -> System.out.println("DIAG " + l));
                } catch (IOException ignored) {
                }
            }
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void expect(int status, Response r) {
        if (r.status() != status) {
            throw new IllegalStateException("Expected " + status + " but got " + r.status() + ": " + r.body());
        }
    }
}
