package com.finflow.controller;

import com.finflow.domain.entity.Refund;
import com.finflow.domain.enums.PaymentStatus;
import com.finflow.domain.enums.RefundStatus;
import com.finflow.dto.request.PaymentRequest;
import com.finflow.dto.request.RefundRequest;
import com.finflow.dto.response.PaymentResponse;
import com.finflow.service.PaymentService;
import com.finflow.service.RefundService;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * The payment API: create (idempotent, needs an {@code Idempotency-Key} header), read, list and
 * refund. Creation is delegated to {@link com.finflow.service.PaymentService}, which holds the
 * interesting logic.
 */
@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
public class PaymentController {

  private final PaymentService paymentService;
  private final RefundService refundService;

  @PostMapping
  public ResponseEntity<PaymentResponse> create(
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @Valid @RequestBody PaymentRequest request,
      Authentication auth) {
    UUID merchantId = merchantId(auth);
    var payment =
        paymentService.createPayment(
            merchantId,
            request.amount(),
            request.currency(),
            idempotencyKey,
            request.description(),
            request.metadata());
    return ResponseEntity.status(HttpStatus.CREATED).body(PaymentResponse.from(payment));
  }

  @GetMapping("/{id}")
  public PaymentResponse get(@PathVariable UUID id, Authentication auth) {
    var payment = paymentService.getPayment(merchantId(auth), id);
    return PaymentResponse.from(payment, refundService.refundableAmount(payment));
  }

  @GetMapping
  public Page<PaymentResponse> list(
      @RequestParam(required = false) List<PaymentStatus> status,
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
          Pageable pageable,
      Authentication auth) {
    return paymentService
        .listPayments(merchantId(auth), status, pageable)
        .map(PaymentResponse::from);
  }

  @PostMapping("/{id}/refund")
  public ResponseEntity<RefundResponse> refund(
      @PathVariable UUID id, @Valid @RequestBody RefundRequest request, Authentication auth) {
    Refund refund = refundService.refund(merchantId(auth), id, request.amount(), request.reason());
    return ResponseEntity.ok(RefundResponse.from(refund));
  }

  @PostMapping("/{id}/capture")
  public PaymentResponse capture(@PathVariable UUID id, Authentication auth) {
    // Payments are auto-captured (PROCESSING → SUCCEEDED immediately on creation)
    return PaymentResponse.from(paymentService.getPayment(merchantId(auth), id));
  }

  private UUID merchantId(Authentication auth) {
    return (UUID) auth.getPrincipal();
  }

  record RefundResponse(
      UUID id, UUID paymentId, long amount, String reason, RefundStatus status, Instant createdAt) {
    static RefundResponse from(Refund r) {
      return new RefundResponse(
          r.getId(),
          r.getPaymentId(),
          r.getAmount(),
          r.getReason(),
          r.getStatus(),
          r.getCreatedAt());
    }
  }
}
