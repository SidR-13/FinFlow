package com.finflow.dto.response;

import java.util.UUID;

public record TokenResponse(
        String token,
        UUID merchantId,
        String email,
        String name
) {}
