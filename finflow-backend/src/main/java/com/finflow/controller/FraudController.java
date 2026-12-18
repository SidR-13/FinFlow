package com.finflow.controller;

import com.finflow.dto.response.PaymentResponse;
import com.finflow.service.PaymentService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Payments with a fraud score at or above a threshold, for the dashboard's fraud alerts page. */
@RestController
@RequestMapping("/api/v1/fraud")
@RequiredArgsConstructor
public class FraudController {

  private final PaymentService paymentService;

  @GetMapping("/alerts")
  public Page<PaymentResponse> alerts(
      @RequestParam(defaultValue = "50") int minScore,
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
          Pageable pageable,
      Authentication auth) {
    return paymentService
        .listFraudAlerts(merchantId(auth), minScore, pageable)
        .map(PaymentResponse::from);
  }

  @GetMapping("/{paymentId}")
  public PaymentResponse detail(@PathVariable UUID paymentId, Authentication auth) {
    // PaymentResponse already includes fraudScore and fraudFlags
    return PaymentResponse.from(paymentService.getPayment(merchantId(auth), paymentId));
  }

  private UUID merchantId(Authentication auth) {
    return (UUID) auth.getPrincipal();
  }
}
