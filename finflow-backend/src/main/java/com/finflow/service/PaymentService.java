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

    // 2. Acquire in-flight lock to prevent concurrent duplicate requests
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

    // PROCESSING -> SUCCEEDED + double-entry ledger (both in same transaction)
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
