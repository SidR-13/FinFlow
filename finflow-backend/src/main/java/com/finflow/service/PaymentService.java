package com.finflow.service;

import com.finflow.domain.Timestamps;
import com.finflow.domain.entity.Payment;
import com.finflow.domain.entity.WebhookEvent;
import com.finflow.domain.enums.PaymentStatus;
import com.finflow.domain.enums.RefundStatus;
import com.finflow.domain.enums.WebhookStatus;
import com.finflow.domain.repository.PaymentRepository;
import com.finflow.domain.repository.WebhookEventRepository;
import com.finflow.exception.IdempotencyConflictException;
import com.finflow.exception.IdempotencyKeyReusedException;
import com.finflow.exception.InvalidPaymentStateException;
import com.finflow.exception.MerchantBusyException;
import com.finflow.exception.PaymentNotFoundException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Creates payments. This is where the idempotency guard, the per-merchant limits, fraud scoring,
 * the ledger and the webhook queue are put in order.
 *
 * <p>One call to {@link #createPayment} does this:
 *
 * <ol>
 *   <li>Redis is asked whether this (merchant, key) already has a committed payment. If so, that
 *       payment is returned.
 *   <li>Otherwise the key's lock is taken in Redis. If someone else holds it, the same request is
 *       still running and the caller gets 409.
 *   <li>Within the merchant's in-flight limit, one database transaction looks the key up and, if it
 *       is new, scores the payment, saves it, writes its two ledger entries and queues its webhook
 *       event.
 *   <li>After COMMIT, the payment's id is cached in Redis and the lock is released.
 * </ol>
 *
 * <p>Redis only makes this fast. The unique index on {@code (merchant_id, idempotency_key)}
 * decides: if Redis is down, or two requests do reach the insert, one commits and the other returns
 * the payment that committed.
 *
 * <p><b>Lock expiry.</b> The Redis lock lasts 30 seconds. This code assumes a payment normally
 * takes far less, and does not rely on that: if a request outlives its lock and a duplicate starts,
 * the unique index stops the second payment and the duplicate returns the first one.
 *
 * <p><b>Webhook queue.</b> The webhook event is a row written in the same transaction as the
 * payment and its ledger entries, in the style of a transactional outbox. A payment and its event
 * therefore exist together or not at all, and no HTTP call to a merchant is made inside the
 * transaction. The event is sent later by {@link WebhookRetryScheduler}.
 */
@Service
@RequiredArgsConstructor
public class PaymentService {

  private final PaymentRepository paymentRepository;
  private final IdempotencyService idempotencyService;
  private final FraudService fraudService;
  private final LedgerService ledgerService;
  private final WebhookEventRepository webhookEventRepository;
  private final TransactionTemplate transactionTemplate;
  private final MerchantInFlightLimiter inFlightLimiter;

  /**
   * Deliberately not {@code @Transactional}: the idempotency key must be cached and unlocked only
   * after the payment has committed. Otherwise a duplicate can see an id that is not visible yet,
   * or an id whose transaction later rolls back.
   */
  public Payment createPayment(
      UUID merchantId,
      long amountCents,
      String currency,
      String idempotencyKey,
      String description,
      String metadata) {
    String requestHash = RequestFingerprint.of(amountCents, currency, description, metadata);

    // 1. Fast path: Redis cache hit means this payment has already committed
    Optional<Payment> cached =
        idempotencyService
            .getStoredResponse(merchantId, idempotencyKey)
            .flatMap(
                id -> paymentRepository.findByIdAndMerchantId(UUID.fromString(id), merchantId));
    if (cached.isPresent()) {
      return replayOf(cached.get(), requestHash, idempotencyKey);
    }

    // 2. Acquire the key's lock so that a duplicate arriving while this request runs is answered
    //    with 409 instead of doing the work twice. It lasts 30 s (see the class comment).
    String lockToken =
        idempotencyService
            .tryLock(merchantId, idempotencyKey)
            .orElseThrow(() -> new IdempotencyConflictException(idempotencyKey));

    try {
      // 3. Database check, then the payment itself. execute() returns after COMMIT.
      Payment payment;
      try {
        // The permit is taken first: the transaction is what takes a connection.
        payment =
            inFlightLimiter.run(
                merchantId,
                () ->
                    transactionTemplate.execute(
                        tx ->
                            paymentRepository
                                .findByMerchantIdAndIdempotencyKey(merchantId, idempotencyKey)
                                .orElseGet(
                                    () ->
                                        process(
                                            merchantId,
                                            amountCents,
                                            currency,
                                            idempotencyKey,
                                            description,
                                            metadata,
                                            requestHash))));
      } catch (DataIntegrityViolationException e) {
        // The lock did not exclude a duplicate (it expired, for example) and the unique index
        // did. Our transaction has rolled back, so return the payment that committed.
        payment =
            paymentRepository
                .findByMerchantIdAndIdempotencyKey(merchantId, idempotencyKey)
                .orElseThrow(() -> e);
      } catch (PessimisticLockingFailureException e) {
        // lock_timeout on the velocity lock; the transaction has rolled back.
        throw new MerchantBusyException(e);
      }

      // 4. Committed, so it is now safe to publish
      idempotencyService.storeResponse(merchantId, idempotencyKey, payment.getId().toString());
      return replayOf(payment, requestHash, idempotencyKey);
    } finally {
      idempotencyService.releaseLock(merchantId, idempotencyKey, lockToken);
    }
  }

  /** An existing payment answers a request only if that request has the body that created it. */
  private Payment replayOf(Payment payment, String requestHash, String idempotencyKey) {
    if (payment.getRequestHash() != null && !payment.getRequestHash().equals(requestHash)) {
      throw new IdempotencyKeyReusedException(idempotencyKey);
    }
    return payment;
  }

  /**
   * Scores, saves and settles one new payment. It runs inside the transaction opened by {@link
   * #createPayment}, so the payment, its status changes, its ledger entries and its webhook event
   * commit together or not at all.
   */
  private Payment process(
      UUID merchantId,
      long amountCents,
      String currency,
      String idempotencyKey,
      String description,
      String metadata,
      String requestHash) {
    // Fraud evaluation BEFORE any money movement
    FraudService.FraudResult fraud = fraudService.evaluate(merchantId, amountCents);

    Payment payment =
        Payment.builder()
            .merchantId(merchantId)
            .amount(amountCents)
            .currency(currency)
            .idempotencyKey(idempotencyKey)
            .description(description)
            .metadata(metadata)
            .requestHash(requestHash)
            .fraudScore(fraud.score())
            .fraudFlags(fraud.flags())
            .status(PaymentStatus.PENDING)
            .build();
    payment = paymentRepository.save(payment);

    payment = transitionStatus(payment, PaymentStatus.PROCESSING);

    // Auto-reject high fraud scores: no ledger entry and no webhook
    if (fraud.rejected()) {
      return transitionStatus(payment, PaymentStatus.FAILED);
    }

    // PROCESSING -> SUCCEEDED + double-entry ledger (both in same transaction).
    // The webhook event is queued here too, rather than sent: see the class comment.
    payment = transitionStatus(payment, PaymentStatus.SUCCEEDED);
    ledgerService.recordPayment(payment.getId(), amountCents, currency);
    enqueueWebhook(merchantId, payment.getId(), "payment.succeeded", payment, null);
    return payment;
  }

  @Transactional(readOnly = true)
  public Payment getPayment(UUID merchantId, UUID paymentId) {
    return paymentRepository
        .findByIdAndMerchantId(paymentId, merchantId)
        .orElseThrow(() -> new PaymentNotFoundException(paymentId));
  }

  @Transactional(readOnly = true)
  public Page<Payment> listPayments(
      UUID merchantId, List<PaymentStatus> statuses, Pageable pageable) {
    if (statuses != null && !statuses.isEmpty()) {
      return paymentRepository.findByMerchantIdAndStatusIn(merchantId, statuses, pageable);
    }
    return paymentRepository.findByMerchantId(merchantId, pageable);
  }

  @Transactional(readOnly = true)
  public Page<Payment> listFraudAlerts(UUID merchantId, int minScore, Pageable pageable) {
    return paymentRepository.findFraudAlerts(merchantId, minScore, pageable);
  }

  @Transactional(readOnly = true)
  public long sumChargedVolume(UUID merchantId) {
    // Every payment that took money, whether or not some of it was returned later.
    return paymentRepository.sumAmountByMerchantAndStatusIn(
        merchantId,
        List.of(PaymentStatus.SUCCEEDED, PaymentStatus.PARTIALLY_REFUNDED, PaymentStatus.REFUNDED));
  }

  @Transactional(readOnly = true)
  public long sumRefunded(UUID merchantId) {
    return paymentRepository.sumRefundedByMerchant(merchantId, RefundStatus.SUCCEEDED);
  }

  @Transactional(readOnly = true)
  public long countByStatus(UUID merchantId, PaymentStatus status) {
    return paymentRepository.countByMerchantIdAndStatus(merchantId, status);
  }

  @Transactional(readOnly = true)
  public long countAll(UUID merchantId) {
    return paymentRepository.countByMerchantId(merchantId);
  }

  @Transactional(readOnly = true)
  public long countFraudAlerts(UUID merchantId, int minScore) {
    return paymentRepository.countFraudAlerts(merchantId, minScore);
  }

  private Payment transitionStatus(Payment payment, PaymentStatus next) {
    if (!payment.getStatus().canTransitionTo(next)) {
      throw new InvalidPaymentStateException(payment.getId(), payment.getStatus(), next);
    }
    payment.setStatus(next);
    return paymentRepository.save(payment);
  }

  /**
   * Queues a webhook event as a row in the caller's transaction. It is due at once ({@code
   * nextRetryAt = now}); {@link WebhookRetryScheduler} picks it up on its next poll.
   */
  private void enqueueWebhook(
      UUID merchantId, UUID paymentId, String eventType, Payment payment, Long refundAmountCents) {
    String payload = buildPayload(eventType, payment, refundAmountCents);
    WebhookEvent event =
        WebhookEvent.builder()
            .merchantId(merchantId)
            .paymentId(paymentId)
            .eventType(eventType)
            .payload(payload)
            .status(WebhookStatus.PENDING)
            .nextRetryAt(Timestamps.now())
            .build();
    webhookEventRepository.save(event);
  }

  private String buildPayload(String eventType, Payment payment, Long refundAmountCents) {
    if (refundAmountCents != null) {
      return String.format(
          "{\"event\":\"%s\",\"payment_id\":\"%s\",\"refund_amount\":%d,\"currency\":\"%s\"}",
          eventType, payment.getId(), refundAmountCents, payment.getCurrency());
    }
    return String.format(
        "{\"event\":\"%s\",\"payment_id\":\"%s\",\"status\":\"%s\",\"currency\":\"%s\",\"created_at\":\"%s\"}",
        eventType,
        payment.getId(),
        payment.getStatus(),
        payment.getCurrency(),
        payment.getCreatedAt());
  }
}
