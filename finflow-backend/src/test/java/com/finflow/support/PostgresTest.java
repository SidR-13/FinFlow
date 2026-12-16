package com.finflow.support;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * The full application on a random port against a real PostgreSQL (random host port).
 * Redis is left to the subclass, so that outage tests can use their own.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        // Loopback only. macOS lets a wildcard listener share a port that another program holds on
        // 127.0.0.1, which then receives the test's requests (docs/audit/d41).
        "server.address=127.0.0.1",
        "app.jwt.secret=test-only-secret-that-is-at-least-32-bytes-long",
        "app.rate-limit.payments-per-minute=100000",
        // Tests call the webhook scheduler themselves, so keep the timer out of the way.
        "app.webhook.scheduler-interval-ms=3600000"
})
@Import(PostgresTest.EmptyDatabase.class)
public abstract class PostgresTest {

    // Started once per JVM and shared by every test class; Testcontainers removes it afterwards.
    @ServiceConnection
    protected static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        POSTGRES.start();
    }

    /**
     * Runs the real migrations, then removes the demo seed rows. This happens before the
     * webhook scheduler starts, so tests never call the seeded external URL.
     */
    @TestConfiguration
    static class EmptyDatabase {
        @Bean
        FlywayMigrationStrategy migrateThenEmpty(javax.sql.DataSource dataSource) {
            return flyway -> {
                flyway.migrate();
                new JdbcTemplate(dataSource).execute(
                        "TRUNCATE webhook_events, refunds, ledger_entries, payments, api_keys, merchants CASCADE");
            };
        }
    }

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcTemplate jdbc;

    protected ApiClient api;

    @BeforeEach
    void createApiClient() {
        api = new ApiClient("http://127.0.0.1:" + port);
    }

    protected long count(String sql, Object... args) {
        Long n = jdbc.queryForObject(sql, Long.class, args);
        return n == null ? 0 : n;
    }

    protected long paymentRows(ApiClient.Merchant m) {
        return count("SELECT COUNT(*) FROM payments WHERE merchant_id = ?", m.id());
    }

    protected long ledgerRows(ApiClient.Merchant m) {
        return count("SELECT COUNT(*) FROM ledger_entries l JOIN payments p ON p.id = l.payment_id "
                + "WHERE p.merchant_id = ?", m.id());
    }
}
