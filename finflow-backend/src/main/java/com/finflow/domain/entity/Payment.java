package com.finflow.domain.entity;

import com.finflow.domain.Timestamps;
import com.finflow.domain.enums.PaymentStatus;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.JdbcType;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.dialect.PostgreSQLEnumJdbcType;
import org.hibernate.type.SqlTypes;

/**
 * A payment. {@code (merchant_id, idempotency_key)} is unique in the database, which is what
 * finally prevents a duplicate. {@code requestHash} fingerprints the request that created it, so
 * that the same key with a different body can be refused.
 */
@Entity
@Table(name = "payments")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Payment {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "merchant_id", nullable = false)
  private UUID merchantId;

  @Column(nullable = false)
  private Long amount;

  @Column(nullable = false, length = 3)
  @Builder.Default
  private String currency = "USD";

  @Enumerated(EnumType.STRING)
  @JdbcType(PostgreSQLEnumJdbcType.class)
  @Column(nullable = false, columnDefinition = "payment_status")
  @Builder.Default
  private PaymentStatus status = PaymentStatus.PENDING;

  @Column(name = "idempotency_key", nullable = false)
  private String idempotencyKey;

  private String description;

  // Fingerprint of the creating request; null for rows older than this column.
  @Column(name = "request_hash", length = 64)
  private String requestHash;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(columnDefinition = "jsonb")
  private String metadata;

  @Column(name = "fraud_score")
  private Integer fraudScore;

  @JdbcTypeCode(SqlTypes.ARRAY)
  @Column(name = "fraud_flags", columnDefinition = "text[]")
  private List<String> fraudFlags;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @PrePersist
  void prePersist() {
    createdAt = Timestamps.now();
    updatedAt = Timestamps.now();
  }

  @PreUpdate
  void preUpdate() {
    updatedAt = Timestamps.now();
  }
}
