package com.finflow.service;

import com.finflow.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RateLimitService {

    private final StringRedisTemplate redisTemplate;
    private final AppProperties props;

    public boolean isAllowed(UUID merchantId, String endpoint) {
        String key = buildKey(merchantId, endpoint);
        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1) {
            // Set expiry on first increment; 2 min window guarantees key outlives the 1-min bucket
            redisTemplate.expire(key, Duration.ofMinutes(2));
        }
        int limit = resolveLimit(endpoint);
        return count != null && count <= limit;
    }

    private String buildKey(UUID merchantId, String endpoint) {
        long minuteBucket = Instant.now().getEpochSecond() / 60;
        return String.format("rl:%s:%s:%d", merchantId, endpoint, minuteBucket);
    }

    private int resolveLimit(String endpoint) {
        return switch (endpoint) {
            case "payments" -> props.getRateLimit().getPaymentsPerMinute();
            default         -> props.getRateLimit().getPaymentsPerMinute();
        };
    }
}
