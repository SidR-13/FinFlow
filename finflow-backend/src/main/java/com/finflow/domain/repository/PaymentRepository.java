package com.finflow.domain.repository;

import com.finflow.domain.entity.Payment;
import com.finflow.domain.enums.PaymentStatus;
import com.finflow.domain.enums.RefundStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Database access for payments, including the row lock used by refunds and the per-merchant
 * advisory lock used by the velocity rule.
 */
public interface PaymentRepository extends JpaRepository<Payment, UUID> {

  Optional<Payment> findByIdAndMerchantId(UUID id, UUID merchantId);

  Page<Payment> findByMerchantId(UUID merchantId, Pageable pageable);

  // SELECT ... FOR UPDATE: callers for the same payment queue until the holder commits.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT p FROM Payment p WHERE p.id = :id AND p.merchantId = :merchantId")
  Optional<Payment> findForUpdate(@Param("id") UUID id, @Param("merchantId") UUID merchantId);

  Page<Payment> findByMerchantIdAndStatusIn(
      UUID merchantId, List<PaymentStatus> statuses, Pageable pageable);

  Optional<Payment> findByMerchantIdAndIdempotencyKey(UUID merchantId, String idempotencyKey);

  // Caps every later lock wait in this transaction (the "true" makes it local to the transaction).
  @Query(value = "SELECT set_config('lock_timeout', :timeout, true)", nativeQuery = true)
  String setLockTimeout(@Param("timeout") String timeout);

  // Held until the transaction ends, so one merchant's payments are scored and inserted one at a
  // time.
  // The subquery is there because pg_advisory_xact_lock returns void, which Hibernate cannot map.
  @Query(
      value =
          "SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended(CAST(:merchantId AS text), 0))) AS l",
      nativeQuery = true)
  int lockMerchantForVelocity(@Param("merchantId") UUID merchantId);

  // Velocity check: how many payments has this merchant created in the last window?
  @Query(
      "SELECT COUNT(p) FROM Payment p WHERE p.merchantId = :merchantId AND p.createdAt >= :since")
  long countRecentByMerchant(@Param("merchantId") UUID merchantId, @Param("since") Instant since);

  // Dashboard: volume of payments in the given statuses
  // Uses parameters (not JPQL literals) so @JdbcType(PostgreSQLEnumJdbcType) handles the cast.
  @Query(
      "SELECT COALESCE(SUM(p.amount), 0) FROM Payment p WHERE p.merchantId = :merchantId AND p.status IN :statuses")
  long sumAmountByMerchantAndStatusIn(
      @Param("merchantId") UUID merchantId, @Param("statuses") List<PaymentStatus> statuses);

  @Query(
      "SELECT COALESCE(SUM(r.amount), 0) FROM Refund r, Payment p "
          + "WHERE r.paymentId = p.id AND p.merchantId = :merchantId AND r.status = :status")
  long sumRefundedByMerchant(
      @Param("merchantId") UUID merchantId, @Param("status") RefundStatus status);

  // Metrics: total payment count for a merchant across all statuses
  long countByMerchantId(UUID merchantId);

  // Metrics: count by specific status (succeeded, failed, etc.)
  long countByMerchantIdAndStatus(UUID merchantId, PaymentStatus status);

  // Fraud alerts: payments above a risk score threshold, highest risk first
  @Query(
      "SELECT p FROM Payment p WHERE p.merchantId = :merchantId AND p.fraudScore >= :minScore ORDER BY p.fraudScore DESC")
  Page<Payment> findFraudAlerts(
      @Param("merchantId") UUID merchantId, @Param("minScore") int minScore, Pageable pageable);

  // Metrics: count of fraud-flagged payments
  @Query(
      "SELECT COUNT(p) FROM Payment p WHERE p.merchantId = :merchantId AND p.fraudScore >= :minScore")
  long countFraudAlerts(@Param("merchantId") UUID merchantId, @Param("minScore") int minScore);
}
