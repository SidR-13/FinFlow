package com.finflow;

import com.finflow.support.ApiClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The demo credentials that the migrations seed must work. Uses its own, unemptied database. */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1",
        "app.jwt.secret=test-only-secret-that-is-at-least-32-bytes-long",
        "app.webhook.scheduler-interval-ms=3600000"
})
class SeedDataTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @LocalServerPort
    private int port;

    @Test
    void seededApiKeyAuthenticatesAsTheDemoMerchant() {
        var api = new ApiClient("http://127.0.0.1:" + port);

        var response = api.get("/api/v1/payments", Map.of("X-API-Key", "pk_live_demo_testkey_0001"));

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body().get("totalElements").asLong()).isPositive();
    }
}
