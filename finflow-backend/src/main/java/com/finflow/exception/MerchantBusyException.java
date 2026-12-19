package com.finflow.exception;

/** The merchant has too many payments in flight. Retrying with the same idempotency key is safe. */
public class MerchantBusyException extends RuntimeException {
  public MerchantBusyException(Throwable cause) {
    super(
        "Too many payments in progress for this merchant. Retry with the same idempotency key.",
        cause);
  }
}
