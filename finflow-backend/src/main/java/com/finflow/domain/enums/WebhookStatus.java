package com.finflow.domain.enums;

/**
 * Where a webhook event is in its delivery: waiting, delivered, failed and due for a retry, or
 * given up (dead letter).
 */
public enum WebhookStatus {
  PENDING,
  DELIVERED,
  FAILED,
  DEAD_LETTER
}
