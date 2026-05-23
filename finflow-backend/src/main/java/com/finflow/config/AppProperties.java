package com.finflow.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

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

    @Getter @Setter
    public static class Jwt {
        private String secret = "dev_secret_replace_in_production_must_be_256_bits_long";
        private long expirationMs = 86400000;
    }

    @Getter @Setter
    public static class Cors {
        private List<String> allowedOrigins = List.of("http://localhost:5173");
    }

    @Getter @Setter
    public static class RateLimit {
        private int paymentsPerMinute = 100;
    }

    @Getter @Setter
    public static class Idempotency {
        private int ttlHours = 24;
    }

    @Getter @Setter
    public static class Webhook {
        private List<Integer> retryDelaysMinutes = List.of(1, 5, 30, 120);
    }
}
