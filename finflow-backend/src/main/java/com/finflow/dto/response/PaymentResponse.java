package com.finflow.dto.response;

import com.finflow.domain.entity.Payment;
import com.finflow.domain.enums.PaymentStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PaymentResponse(
        UUID id,
        UUID merchantId,
        long amount,
        String currency,
        PaymentStatus status,
        String idempotencyKey,
        String description,
        String metadata,
        int fraudScore,
        List<String> fraudFlags,
        Instant createdAt,
        Instant updatedAt,
        /** Amount minus refunds already made. Only on a single payment; absent in lists. */
        Long refundableAmount
) {
    public static PaymentResponse from(Payment p) {
        return from(p, null);
    }

    public static PaymentResponse from(Payment p, Long refundableAmount) {
        return new PaymentResponse(
                p.getId(),
                p.getMerchantId(),
                p.getAmount(),
                p.getCurrency(),
                p.getStatus(),
                p.getIdempotencyKey(),
                p.getDescription(),
                p.getMetadata(),
                p.getFraudScore() != null ? p.getFraudScore() : 0,
                p.getFraudFlags() != null ? p.getFraudFlags() : List.of(),
                p.getCreatedAt(),
                p.getUpdatedAt(),
                refundableAmount
        );
    }
}
