package com.finflow.domain.entity;

import com.finflow.domain.Timestamps;
import com.finflow.domain.enums.AccountType;
import com.finflow.domain.enums.EntryType;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.JdbcType;
import org.hibernate.dialect.PostgreSQLEnumJdbcType;

/** One side (debit or credit) of a double-entry ledger movement for a payment. */
@Entity
@Table(name = "ledger_entries")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LedgerEntry {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "payment_id", nullable = false)
  private UUID paymentId;

  @Enumerated(EnumType.STRING)
  @JdbcType(PostgreSQLEnumJdbcType.class)
  @Column(name = "account_type", nullable = false, columnDefinition = "account_type")
  private AccountType accountType;

  @Enumerated(EnumType.STRING)
  @JdbcType(PostgreSQLEnumJdbcType.class)
  @Column(name = "entry_type", nullable = false, columnDefinition = "entry_type")
  private EntryType entryType;

  @Column(nullable = false)
  private Long amount;

  @Column(nullable = false, length = 3)
  @Builder.Default
  private String currency = "USD";

  private String description;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @PrePersist
  void prePersist() {
    createdAt = Timestamps.now();
  }
}
