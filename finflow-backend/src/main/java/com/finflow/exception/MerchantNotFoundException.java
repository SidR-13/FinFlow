package com.finflow.exception;

import java.util.UUID;

public class MerchantNotFoundException extends RuntimeException {
    public MerchantNotFoundException(UUID merchantId) {
        super("Merchant not found: " + merchantId);
    }

    public MerchantNotFoundException(String email) {
        super("Merchant not found with email: " + email);
    }
}
