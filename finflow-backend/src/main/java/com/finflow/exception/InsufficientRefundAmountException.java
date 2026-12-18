package com.finflow.exception;

import java.util.UUID;

/** A refund is larger than what is left of the payment (answered with 422). */
public class InsufficientRefundAmountException extends RuntimeException {
  public InsufficientRefundAmountException(
      UUID paymentId, long originalAmount, long alreadyRefunded, long requested) {
    super(
        String.format(
            "Refund of %d cents exceeds available balance for payment %s "
                + "(original=%d, already_refunded=%d, available=%d)",
            requested,
            paymentId,
            originalAmount,
            alreadyRefunded,
            originalAmount - alreadyRefunded));
  }
}
