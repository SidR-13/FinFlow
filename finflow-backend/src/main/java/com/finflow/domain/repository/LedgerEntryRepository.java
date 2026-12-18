package com.finflow.domain.repository;

import com.finflow.domain.entity.LedgerEntry;
import com.finflow.domain.enums.EntryType;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Database access for ledger entries and the merchant balance. */
public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

  List<LedgerEntry> findByPaymentId(UUID paymentId);

  // All entries for payments belonging to a merchant, newest first
  @Query(
      """
            SELECT l FROM LedgerEntry l
            JOIN Payment p ON l.paymentId = p.id
            WHERE p.merchantId = :merchantId
            ORDER BY l.createdAt DESC
            """)
  Page<LedgerEntry> findByMerchantId(@Param("merchantId") UUID merchantId, Pageable pageable);

  // Net revenue: credits minus debits over REVENUE and its contra account REFUND (refunds are
  // debits there)
  @Query(
      """
            SELECT COALESCE(SUM(CASE WHEN l.entryType = 'CREDIT' THEN l.amount ELSE -l.amount END), 0)
            FROM LedgerEntry l
            JOIN Payment p ON l.paymentId = p.id
            WHERE p.merchantId = :merchantId AND l.accountType IN ('REVENUE', 'REFUND')
            """)
  long calculateBalanceByMerchant(@Param("merchantId") UUID merchantId);

  // Sum of a specific entry type for a payment (used to validate refund amounts)
  @Query(
      "SELECT COALESCE(SUM(l.amount), 0) FROM LedgerEntry l WHERE l.paymentId = :paymentId AND l.entryType = :entryType")
  long sumByPaymentIdAndEntryType(
      @Param("paymentId") UUID paymentId, @Param("entryType") EntryType entryType);
}
