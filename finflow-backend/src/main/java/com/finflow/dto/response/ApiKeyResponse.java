package com.finflow.dto.response;

import com.finflow.domain.entity.ApiKey;

import java.time.Instant;
import java.util.UUID;

public record ApiKeyResponse(
        UUID id,
        String prefix,
        boolean active,
        Instant lastUsedAt,
        Instant createdAt
) {
    public static ApiKeyResponse from(ApiKey key) {
        return new ApiKeyResponse(
                key.getId(),
                key.getPrefix(),
                key.isActive(),
                key.getLastUsedAt(),
                key.getCreatedAt()
        );
    }

    /** Returned only at creation time — the only moment the raw key is visible. */
    public record Created(UUID id, String prefix, String apiKey, Instant createdAt) {
        public static Created from(ApiKey key, String rawKey) {
            return new Created(key.getId(), key.getPrefix(), rawKey, key.getCreatedAt());
        }
    }
}
