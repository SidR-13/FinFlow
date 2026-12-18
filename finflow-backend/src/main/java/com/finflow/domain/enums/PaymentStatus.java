package com.finflow.domain.enums;

/**
 * The states of a payment. {@link #canTransitionTo} holds the rules, so every change of state is
 * checked in one place.
 */
public enum PaymentStatus {
  PENDING,
  PROCESSING,
  SUCCEEDED,
  FAILED,
  REFUNDED,
  PARTIALLY_REFUNDED;

  public boolean canTransitionTo(PaymentStatus next) {
    return switch (this) {
      case PENDING -> next == PROCESSING;
      case PROCESSING -> next == SUCCEEDED || next == FAILED;
      case SUCCEEDED -> next == REFUNDED || next == PARTIALLY_REFUNDED;
      case PARTIALLY_REFUNDED -> next == REFUNDED;
      default -> false;
    };
  }
}
