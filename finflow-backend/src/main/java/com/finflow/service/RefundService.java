package com.finflow.service;

import com.finflow.domain.Timestamps;
import com.finflow.domain.entity.Payment;
import com.finflow.domain.entity.Refund;
import com.finflow.domain.entity.WebhookEvent;
import com.finflow.domain.enums.PaymentStatus;
import com.finflow.domain.enums.RefundStatus;
import com.finflow.domain.enums.WebhookStatus;
import com.finflow.domain.repository.PaymentRepository;
import com.finflow.domain.repository.RefundRepository;
import com.finflow.domain.repository.WebhookEventRepository;
import com.finflow.exception.InsufficientRefundAmountException;
import com.finflow.exception.InvalidPaymentStateException;
import com.finflow.exception.PaymentNotFoundException;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Refunds, full or partial. One transaction locks the payment row, checks that the refund fits in
 * what is left, records it, moves the payment to its new status, writes the reversing ledger
 * entries and queues the webhook event. The row lock makes concurrent refunds of one payment take
 * turns, so their total can never pass the amount charged.
 */
@Service
@RequiredArgsConstructor
public class RefundService {

  private final PaymentRepository paymentRepository;
  private final RefundRepository refundRepository;
  private final LedgerService ledgerService;
  private final WebhookEventRepository webhookEventRepository;

  @Transactional
  public Refund refund(UUID merchantId, UUID paymentId, long amountCents, String reason) {
    // Lock the payment row first, so that the refunded total read below cannot be stale.
    Payment payment =
        paymentRepository
            .findForUpdate(paymentId, merchantId)
            .orElseThrow(() -> new PaymentNotFoundException(paymentId));

    PaymentStatus current = payment.getStatus();
    if (!isRefundable(current)) {
      throw new InvalidPaymentStateException(paymentId, current, PaymentStatus.REFUNDED);
    }

    // Guard: can't refund more than was originally charged
    long alreadyRefunded = refunded(paymentId);
    long available = payment.getAmount() - alreadyRefunded;
    if (amountCents > available) {
      throw new InsufficientRefundAmountException(
          paymentId, payment.getAmount(), alreadyRefunded, amountCents);
    }

    // Persist the refund record first
    Refund refund =
        Refund.builder()
            .paymentId(paymentId)
            .amount(amountCents)
            .reason(reason)
            .status(RefundStatus.SUCCEEDED)
            .build();
    refund = refundRepository.save(refund);

    // Determine new payment status
    long totalRefunded = alreadyRefunded + amountCents;
    PaymentStatus newStatus =
        totalRefunded >= payment.getAmount()
            ? PaymentStatus.REFUNDED
            : PaymentStatus.PARTIALLY_REFUNDED;

    // Apply transition. PARTIALLY_REFUNDED → PARTIALLY_REFUNDED means no status change —
    // the state machine only tracks PARTIALLY_REFUNDED → REFUNDED as a transition, so skip
    // the save when the status is unchanged (subsequent partial refunds on the same payment).
    if (newStatus != current) {
      if (!current.canTransitionTo(newStatus)) {
        throw new InvalidPaymentStateException(paymentId, current, newStatus);
      }
      payment.setStatus(newStatus);
      paymentRepository.save(payment);
    }

    // Double-entry ledger reversal — must run inside this transaction (MANDATORY propagation)
    ledgerService.recordRefund(paymentId, amountCents, payment.getCurrency());

    // Enqueue webhook
    String eventType =
        newStatus == PaymentStatus.REFUNDED ? "payment.refunded" : "payment.partially_refunded";
    enqueueWebhook(merchantId, paymentId, eventType, payment, amountCents);

    return refund;
  }

  /** For display. The limit itself is enforced by {@link #refund}, under the row lock. */
  @Transactional(readOnly = true)
  public long refundableAmount(Payment payment) {
    return isRefundable(payment.getStatus()) ? payment.getAmount() - refunded(payment.getId()) : 0;
  }

  private static boolean isRefundable(PaymentStatus status) {
    return status == PaymentStatus.SUCCEEDED || status == PaymentStatus.PARTIALLY_REFUNDED;
  }

  private long refunded(UUID paymentId) {
    return refundRepository.sumSucceededByPaymentId(paymentId, RefundStatus.SUCCEEDED);
  }

  @Transactional(readOnly = true)
  public List<Refund> getRefundsForPayment(UUID merchantId, UUID paymentId) {
    // Verify ownership before returning
    paymentRepository
        .findByIdAndMerchantId(paymentId, merchantId)
        .orElseThrow(() -> new PaymentNotFoundException(paymentId));
    return refundRepository.findByPaymentId(paymentId);
  }

  private void enqueueWebhook(
      UUID merchantId, UUID paymentId, String eventType, Payment payment, long refundAmountCents) {
    String payload =
        String.format(
            "{\"event\":\"%s\",\"payment_id\":\"%s\",\"refund_amount\":%d,\"currency\":\"%s\"}",
            eventType, paymentId, refundAmountCents, payment.getCurrency());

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
}
