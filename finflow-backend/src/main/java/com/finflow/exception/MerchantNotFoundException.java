package com.finflow.exception;

import java.util.UUID;

/** No merchant has this id or email (answered with 404). */
public class MerchantNotFoundException extends RuntimeException {
  public MerchantNotFoundException(UUID merchantId) {
    super("Merchant not found: " + merchantId);
  }

  public MerchantNotFoundException(String email) {
    super("Merchant not found with email: " + email);
  }
}
