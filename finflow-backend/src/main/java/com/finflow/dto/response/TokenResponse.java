package com.finflow.dto.response;

import java.util.UUID;

/** The JWT and the merchant it belongs to, returned by register and login. */
public record TokenResponse(String token, UUID merchantId, String email, String name) {}
