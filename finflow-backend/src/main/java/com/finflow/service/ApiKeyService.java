package com.finflow.service;

import com.finflow.domain.entity.ApiKey;
import com.finflow.domain.repository.ApiKeyRepository;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Generates, lists and revokes API keys. A key is {@code pk_live_} plus 32 random characters; only
 * its bcrypt hash is stored, with the first 16 characters in plaintext as a lookup prefix.
 */
@Service
@RequiredArgsConstructor
public class ApiKeyService {

  private static final String KEY_PREFIX = "pk_live_";
  private static final int RANDOM_BYTES = 24; // 24 bytes → 32 base64url chars
  private static final SecureRandom SECURE_RANDOM = new SecureRandom();

  private final ApiKeyRepository apiKeyRepository;
  private final PasswordEncoder passwordEncoder;

  public record GeneratedKey(ApiKey apiKey, String rawKey) {}

  @Transactional
  public GeneratedKey generateKey(UUID merchantId) {
    byte[] bytes = new byte[RANDOM_BYTES];
    SECURE_RANDOM.nextBytes(bytes);
    String randomPart = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

    String rawKey = KEY_PREFIX + randomPart; // pk_live_ + 32 chars = 40 total
    // Prefix = first 16 chars stored plaintext for fast DB lookup before bcrypt verify
    String prefix = rawKey.substring(0, 16);

    ApiKey apiKey =
        ApiKey.builder()
            .merchantId(merchantId)
            .keyHash(passwordEncoder.encode(rawKey))
            .prefix(prefix)
            .active(true)
            .build();

    return new GeneratedKey(apiKeyRepository.save(apiKey), rawKey);
  }

  @Transactional(readOnly = true)
  public List<ApiKey> listKeys(UUID merchantId) {
    return apiKeyRepository.findByMerchantIdOrderByCreatedAtDesc(merchantId);
  }

  @Transactional
  public void revokeKey(UUID merchantId, UUID keyId) {
    ApiKey key =
        apiKeyRepository
            .findByIdAndMerchantId(keyId, merchantId)
            .orElseThrow(() -> new IllegalArgumentException("API key not found: " + keyId));
    key.setActive(false);
    apiKeyRepository.save(key);
  }
}
