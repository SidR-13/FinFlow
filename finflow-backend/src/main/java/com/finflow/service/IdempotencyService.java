package com.finflow.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class IdempotencyService {

    private static final Duration TTL = Duration.ofHours(24);
    private static final String PREFIX = "idempotency:";

    private final StringRedisTemplate redisTemplate;

    /**
     * Returns the previously stored response if this key has been seen for this merchant,
     * or empty if this is a new request that should proceed.
     */
    public Optional<String> getStoredResponse(UUID merchantId, String idempotencyKey) {
        String value = redisTemplate.opsForValue().get(redisKey(merchantId, idempotencyKey));
        return Optional.ofNullable(value);
    }

    /**
     * Stores the serialized response JSON so the same key returns the same response.
     * Call only after the payment has been fully committed.
     */
    public void storeResponse(UUID merchantId, String idempotencyKey, String responseJson) {
        redisTemplate.opsForValue().set(redisKey(merchantId, idempotencyKey), responseJson, TTL);
    }

    /**
     * Reserves the key atomically with SETNX. Returns true if this caller won the race
     * and may proceed with processing; false means another request is in-flight.
     */
    public boolean tryLock(UUID merchantId, String idempotencyKey) {
        String lockKey = "lock:" + redisKey(merchantId, idempotencyKey);
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(lockKey, "1", Duration.ofSeconds(30));
        return Boolean.TRUE.equals(acquired);
    }

    public void releaseLock(UUID merchantId, String idempotencyKey) {
        redisTemplate.delete("lock:" + redisKey(merchantId, idempotencyKey));
    }

    private String redisKey(UUID merchantId, String idempotencyKey) {
        return PREFIX + merchantId + ":" + idempotencyKey;
    }
}
