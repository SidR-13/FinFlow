package com.finflow.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class IdempotencyService {

    private static final Duration TTL = Duration.ofHours(24);
    private static final String PREFIX = "idempotency:";

    private final StringRedisTemplate redisTemplate;

    // Redis is an accelerator here, not the source of truth: the unique index on
    // (merchant_id, idempotency_key) is. So every method degrades instead of failing.

    /**
     * Returns the previously stored response if this key has been seen for this merchant,
     * or empty if this is a new request or Redis cannot be reached.
     */
    public Optional<String> getStoredResponse(UUID merchantId, String idempotencyKey) {
        try {
            return Optional.ofNullable(redisTemplate.opsForValue().get(redisKey(merchantId, idempotencyKey)));
        } catch (DataAccessException e) {
            log.warn("Redis unavailable, idempotency cache not read: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Stores the serialized response JSON so the same key returns the same response.
     * Call only after the payment has been fully committed.
     */
    public void storeResponse(UUID merchantId, String idempotencyKey, String responseJson) {
        try {
            redisTemplate.opsForValue().set(redisKey(merchantId, idempotencyKey), responseJson, TTL);
        } catch (DataAccessException e) {
            log.warn("Redis unavailable, idempotency cache not written: {}", e.getMessage());
        }
    }

    /**
     * Reserves the key atomically with SETNX. Returns false only if another request holds it.
     * If Redis cannot be reached the caller proceeds, and the database decides.
     */
    public boolean tryLock(UUID merchantId, String idempotencyKey) {
        String lockKey = "lock:" + redisKey(merchantId, idempotencyKey);
        try {
            Boolean acquired = redisTemplate.opsForValue().setIfAbsent(lockKey, "1", Duration.ofSeconds(30));
            return Boolean.TRUE.equals(acquired);
        } catch (DataAccessException e) {
            log.warn("Redis unavailable, proceeding without the idempotency lock: {}", e.getMessage());
            return true;
        }
    }

    public void releaseLock(UUID merchantId, String idempotencyKey) {
        try {
            redisTemplate.delete("lock:" + redisKey(merchantId, idempotencyKey));
        } catch (DataAccessException e) {
            log.warn("Redis unavailable, lock left to expire: {}", e.getMessage());
        }
    }

    private String redisKey(UUID merchantId, String idempotencyKey) {
        return PREFIX + merchantId + ":" + idempotencyKey;
    }
}
