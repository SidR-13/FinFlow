package com.finflow.exception;

/**
 * A request with the same idempotency key is still being processed (answered with 409 and {@code
 * Retry-After: 1}); the client should retry with the same key.
 */
public class IdempotencyConflictException extends RuntimeException {
  public IdempotencyConflictException(String idempotencyKey) {
    super("A request with idempotency key '" + idempotencyKey + "' is already in-flight");
  }
}
