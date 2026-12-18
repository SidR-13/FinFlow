package com.finflow.domain.repository;

import com.finflow.domain.entity.WebhookEvent;
import com.finflow.domain.enums.WebhookStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/**
 * Database access for webhook events, including the single-statement claims that let only one
 * sender take an event at a time.
 */
public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {

  Page<WebhookEvent> findByMerchantIdOrderByCreatedAtDesc(UUID merchantId, Pageable pageable);

  List<WebhookEvent> findByPaymentId(UUID paymentId);

  Optional<WebhookEvent> findByIdAndMerchantId(UUID id, UUID merchantId);

  // Scheduler: pick up all PENDING + FAILED events whose retry window has elapsed
  @Query("SELECT w FROM WebhookEvent w WHERE w.status IN :statuses AND w.nextRetryAt <= :now")
  List<WebhookEvent> findDueForDelivery(
      @Param("statuses") List<WebhookStatus> statuses, @Param("now") Instant now);

  // The claims below are single UPDATE statements, committed at once, so of two instances only one
  // gets the row. The database clock sets and checks the lease, so instance clocks do not matter.
  // claimed_until is left out of the entity, so saving an event never changes a claim.

  /**
   * Claims a due event for the scheduler. Returns 0 if it is no longer due or someone else has it.
   */
  @Transactional
  @Modifying(clearAutomatically = true)
  @Query(
      value =
          """
            UPDATE webhook_events SET claimed_until = now() + make_interval(secs => :leaseSeconds)
            WHERE id = :id AND status IN ('PENDING', 'FAILED') AND next_retry_at <= :now
              AND (claimed_until IS NULL OR claimed_until < now())
            """,
      nativeQuery = true)
  int claimDue(
      @Param("id") UUID id, @Param("now") Instant now, @Param("leaseSeconds") double leaseSeconds);

  /** Claims any undelivered event for a manual retry, due or not. */
  @Transactional
  @Modifying(clearAutomatically = true)
  @Query(
      value =
          """
            UPDATE webhook_events SET claimed_until = now() + make_interval(secs => :leaseSeconds)
            WHERE id = :id AND status <> 'DELIVERED'
              AND (claimed_until IS NULL OR claimed_until < now())
            """,
      nativeQuery = true)
  int claimForManualRetry(@Param("id") UUID id, @Param("leaseSeconds") double leaseSeconds);

  @Transactional
  @Modifying
  @Query(
      value = "UPDATE webhook_events SET claimed_until = NULL WHERE id = :id",
      nativeQuery = true)
  void release(@Param("id") UUID id);
}
