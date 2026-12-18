package com.finflow.exception;

public class IdempotencyKeyReusedException extends RuntimeException {
  public IdempotencyKeyReusedException(String idempotencyKey) {
    super(
        "Idempotency key '"
            + idempotencyKey
            + "' was already used with a different request body. "
            + "Send the original body to get the original result, or use a new key.");
  }
}
