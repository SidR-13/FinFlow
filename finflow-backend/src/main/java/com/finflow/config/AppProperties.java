package com.finflow.config;

import java.time.Duration;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Typed settings under the {@code app.} prefix of {@code application.yaml}. Each nested class is
 * one group: JWT, CORS, the per-minute rate limit, fraud thresholds, webhook retry delays, payment
 * concurrency limits and the API-key cache.
 */
@Component
@ConfigurationProperties(prefix = "app")
@Getter
@Setter
public class AppProperties {

  private Jwt jwt = new Jwt();
  private Cors cors = new Cors();
  private RateLimit rateLimit = new RateLimit();
  private Idempotency idempotency = new Idempotency();
  private Webhook webhook = new Webhook();
  private Fraud fraud = new Fraud();
  private Payments payments = new Payments();
  private ApiKey apiKey = new ApiKey();

  @Getter
  @Setter
  public static class Payments {
    /** Payments per merchant that may hold a database connection at once, per instance. */
    private int maxInFlightPerMerchant = 3;

    /** How long a request waits for one of those slots before getting 429. */
    private Duration permitWait = Duration.ofSeconds(2);

    /** PostgreSQL lock_timeout for the payment transaction. Below the connection timeout. */
    private Duration lockWait = Duration.ofSeconds(3);
  }

  @Getter
  @Setter
  public static class ApiKey {
    /**
     * How long a successful bcrypt check of an API key is remembered, per instance. Zero turns it
     * off. Revocation does not wait for it: the key is read from the database on every request.
     */
    private Duration verifiedCacheTtl = Duration.ofMinutes(10);

    private int verifiedCacheMaxEntries = 10_000;
  }

  @Getter
  @Setter
  public static class Jwt {
    private String secret = "dev_secret_replace_in_production_must_be_256_bits_long";
    private long expirationMs = 86400000;
  }

  @Getter
  @Setter
  public static class Cors {
    private List<String> allowedOrigins = List.of("http://localhost:5173");
  }

  @Getter
  @Setter
  public static class RateLimit {
    private int paymentsPerMinute = 100;
  }

  @Getter
  @Setter
  public static class Idempotency {
    private int ttlHours = 24;
  }

  @Getter
  @Setter
  public static class Fraud {
    /** Amounts at or above this are flagged HIGH_AMOUNT. */
    private long flagAmountCents = 1_000_000;

    /** Amounts at or above this are rejected, whatever the rest of the score says. */
    private long rejectAmountCents = 5_000_000;
  }

  @Getter
  @Setter
  public static class Webhook {
    private List<Integer> retryDelaysMinutes = List.of(1, 5, 30, 120);
  }
}
