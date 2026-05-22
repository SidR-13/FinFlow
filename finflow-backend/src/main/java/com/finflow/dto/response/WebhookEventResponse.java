package com.finflow.dto.response;

import com.finflow.domain.entity.WebhookEvent;
import com.finflow.domain.enums.WebhookStatus;

import java.time.Instant;
import java.util.UUID;

public record WebhookEventResponse(
        UUID id,
        UUID merchantId,
        UUID paymentId,
        String eventType,
        WebhookStatus status,
        int attempts,
        Instant nextRetryAt,
        Instant createdAt
) {
    public static WebhookEventResponse from(WebhookEvent e) {
        return new WebhookEventResponse(
                e.getId(),
                e.getMerchantId(),
                e.getPaymentId(),
                e.getEventType(),
                e.getStatus(),
                e.getAttempts(),
                e.getNextRetryAt(),
                e.getCreatedAt()
        );
    }
}
