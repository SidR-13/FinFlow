package com.finflow.domain.entity;

import com.finflow.domain.Timestamps;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;

/** An API key: its bcrypt hash, the plaintext lookup prefix, and whether it is still active. */
@Entity
@Table(name = "api_keys")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApiKey {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "merchant_id", nullable = false)
  private UUID merchantId;

  @Column(name = "key_hash", nullable = false, unique = true)
  private String keyHash;

  // First 16 chars of the raw key stored plaintext for DB lookup before bcrypt verify
  @Column(nullable = false, length = 20)
  private String prefix;

  @Column(nullable = false)
  @Builder.Default
  private boolean active = true;

  @Column(name = "last_used_at")
  private Instant lastUsedAt;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @PrePersist
  void prePersist() {
    createdAt = Timestamps.now();
  }
}
