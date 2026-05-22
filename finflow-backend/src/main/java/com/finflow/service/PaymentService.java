package com.finflow.service;

import com.finflow.domain.entity.Payment;
import com.finflow.domain.entity.WebhookEvent;
import com.finflow.domain.enums.PaymentStatus;
import com.finflow.domain.enums.WebhookStatus;
import com.finflow.domain.repository.PaymentRepository;
import com.finflow.domain.repository.WebhookEventRepository;
import com.finflow.exception.IdempotencyConflictException;
import com.finflow.exception.InvalidPaymentStateException;
import com.finflow.exception.PaymentNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final IdempotencyService idempotencyService;
    private final FraudService fraudService;
    private final LedgerService ledgerService;
    private final WebhookEventRepository webhookEventRepository;

    @Transactional
    public Payment createPayment(UUID merchantId, long amountCents, String currency,
                                 String idempotencyKey, String description, String metadata) {
        // 1. Fast path: Redis cache hit means this payment was already completed
        Optional<String> cached = idempotencyService.getStoredResponse(merchantId, idempotencyKey);
        if (cached.isPresent()) {
            UUID existingId = UUID.fromString(cached.get());
            return paymentRepository.findByIdAndMerchantId(existingId, merchantId)
                    .orElseThrow(() -> new PaymentNotFoundException(existingId));
        }

        // 2. Acquire in-flight lock to prevent concurrent duplicate requests
        if (!idempotencyService.tryLock(merchantId, idempotencyKey)) {
            throw new IdempotencyConflictException(idempotencyKey);
        }

        try {
            // 3. DB check — handles multi-node race where another instance already committed
            Optional<Payment> existing = paymentRepository.findByMerchantIdAndIdempotencyKey(merchantId, idempotencyKey);
            if (existing.isPresent()) {
                idempotencyService.storeResponse(merchantId, idempotencyKey, existing.get().getId().toString());
                return existing.get();
            }

            // 4. Fraud evaluation BEFORE any money movement
            FraudService.FraudResult fraud = fraudService.evaluate(merchantId, amountCents);

            // 5. Create payment in PENDING
            Payment payment = Payment.builder()
                    .merchantId(merchantId)
                    .amount(amountCents)
                    .currency(currency)
                    .idempotencyKey(idempotencyKey)
                    .description(description)
                    .metadata(metadata)
                    .fraudScore(fraud.score())
                    .fraudFlags(fraud.flags())
                    .status(PaymentStatus.PENDING)
                    .build();
            payment = paymentRepository.save(payment);

            // 6. PENDING → PROCESSING
            payment = transitionStatus(payment, PaymentStatus.PROCESSING);

            // 7. Auto-reject high fraud scores
            if (fraud.rejected()) {
                payment = transitionStatus(payment, PaymentStatus.FAILED);
                enqueueWebhook(merchantId, payment.getId(), "payment.failed", payment, null);
                idempotencyService.storeResponse(merchantId, idempotencyKey, payment.getId().toString());
                return payment;
            }

            // 8. PROCESSING → SUCCEEDED + double-entry ledger (both in same transaction)
            payment = transitionStatus(payment, PaymentStatus.SUCCEEDED);
            ledgerService.recordPayment(payment.getId(), amountCents, currency);

            // 9. Enqueue webhook and cache idempotency response
            enqueueWebhook(merchantId, payment.getId(), "payment.succeeded", payment, null);
            idempotencyService.storeResponse(merchantId, idempotencyKey, payment.getId().toString());

            return payment;

        } finally {
            idempotencyService.releaseLock(merchantId, idempotencyKey);
        }
    }

    @Transactional(readOnly = true)
    public Payment getPayment(UUID merchantId, UUID paymentId) {
        return paymentRepository.findByIdAndMerchantId(paymentId, merchantId)
                .orElseThrow(() -> new PaymentNotFoundException(paymentId));
    }

    @Transactional(readOnly = true)
    public Page<Payment> listPayments(UUID merchantId, PaymentStatus status, Pageable pageable) {
        if (status != null) {
            return paymentRepository.findByMerchantIdAndStatus(merchantId, status, pageable);
        }
        return paymentRepository.findByMerchantId(merchantId, pageable);
    }

    @Transactional(readOnly = true)
    public Page<Payment> listFraudAlerts(UUID merchantId, int minScore, Pageable pageable) {
        return paymentRepository.findFraudAlerts(merchantId, minScore, pageable);
    }

    @Transactional(readOnly = true)
    public long sumSucceededVolume(UUID merchantId) {
        return paymentRepository.sumSucceededAmountByMerchant(merchantId, PaymentStatus.SUCCEEDED);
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

    private void enqueueWebhook(UUID merchantId, UUID paymentId, String eventType,
                                 Payment payment, Long refundAmountCents) {
        String payload = buildPayload(eventType, payment, refundAmountCents);
        WebhookEvent event = WebhookEvent.builder()
                .merchantId(merchantId)
                .paymentId(paymentId)
                .eventType(eventType)
                .payload(payload)
                .status(WebhookStatus.PENDING)
                .nextRetryAt(Instant.now())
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
                eventType, payment.getId(), payment.getStatus(), payment.getCurrency(), payment.getCreatedAt());
    }
}
