package com.finflow.exception;

import com.finflow.domain.enums.PaymentStatus;
import java.util.UUID;

public class InvalidPaymentStateException extends RuntimeException {
  public InvalidPaymentStateException(
      UUID paymentId, PaymentStatus current, PaymentStatus attempted) {
    super(
        String.format("Payment %s cannot transition from %s to %s", paymentId, current, attempted));
  }
}
