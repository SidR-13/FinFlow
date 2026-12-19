package com.finflow.service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

/**
 * The Redis side of idempotency: a 24-hour memory of which payment a (merchant, key) pair produced,
 * and a 30-second lock that stops the same request running twice at once. Every method falls back
 * to "nothing cached, lock taken" when Redis cannot be reached, because the unique index in
 * PostgreSQL, not Redis, is the source of truth.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class IdempotencyService {

  private static final Duration TTL = Duration.ofHours(24);
  private static final String PREFIX = "idempotency:";
  private static final Duration LOCK_TTL = Duration.ofSeconds(30);
  // Lua runs atomically in Redis, so nothing can happen between the compare and the delete.
  private static final RedisScript<Long> COMPARE_AND_DELETE =
      RedisScript.of(
          "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
          Long.class);

  private final StringRedisTemplate redisTemplate;

  // Redis is an accelerator here, not the source of truth: the unique index on
  // (merchant_id, idempotency_key) is. So every method degrades instead of failing.

  /**
   * Returns the previously stored response if this key has been seen for this merchant, or empty if
   * this is a new request or Redis cannot be reached.
   */
  public Optional<String> getStoredResponse(UUID merchantId, String idempotencyKey) {
    try {
      return Optional.ofNullable(
          redisTemplate.opsForValue().get(redisKey(merchantId, idempotencyKey)));
    } catch (DataAccessException e) {
      log.warn("Redis unavailable, idempotency cache not read: {}", e.getMessage());
      return Optional.empty();
    }
  }

  /**
   * Stores the serialized response JSON so the same key returns the same response. Call only after
   * the payment has been fully committed.
   */
  public void storeResponse(UUID merchantId, String idempotencyKey, String responseJson) {
    try {
      redisTemplate.opsForValue().set(redisKey(merchantId, idempotencyKey), responseJson, TTL);
    } catch (DataAccessException e) {
      log.warn("Redis unavailable, idempotency cache not written: {}", e.getMessage());
    }
  }

  /**
   * Reserves the key atomically with SET NX, storing a token that identifies this holder. Returns
   * empty only if another request holds the key. If Redis cannot be reached the caller proceeds,
   * and the database decides.
   */
  public Optional<String> tryLock(UUID merchantId, String idempotencyKey) {
    String token = UUID.randomUUID().toString();
    try {
      Boolean acquired =
          redisTemplate
              .opsForValue()
              .setIfAbsent(lockKey(merchantId, idempotencyKey), token, LOCK_TTL);
      return Boolean.TRUE.equals(acquired) ? Optional.of(token) : Optional.empty();
    } catch (DataAccessException e) {
      log.warn("Redis unavailable, proceeding without the idempotency lock: {}", e.getMessage());
      return Optional.of(token);
    }
  }

  /**
   * Deletes the lock only if it still holds our token. A request that outlived the lock TTL must
   * not release the lock that the next holder acquired.
   */
  public void releaseLock(UUID merchantId, String idempotencyKey, String token) {
    try {
      redisTemplate.execute(
          COMPARE_AND_DELETE, List.of(lockKey(merchantId, idempotencyKey)), token);
    } catch (DataAccessException e) {
      log.warn("Redis unavailable, lock left to expire: {}", e.getMessage());
    }
  }

  private String lockKey(UUID merchantId, String idempotencyKey) {
    return "lock:" + redisKey(merchantId, idempotencyKey);
  }

  private String redisKey(UUID merchantId, String idempotencyKey) {
    return PREFIX + merchantId + ":" + idempotencyKey;
  }
}
