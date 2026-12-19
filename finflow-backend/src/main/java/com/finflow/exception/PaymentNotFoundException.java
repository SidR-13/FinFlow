package com.finflow.exception;

import java.util.UUID;

/** No payment with this id belongs to the merchant (answered with 404). */
public class PaymentNotFoundException extends RuntimeException {
  public PaymentNotFoundException(UUID paymentId) {
    super("Payment not found: " + paymentId);
  }
}
