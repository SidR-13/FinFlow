package com.finflow.controller;

import com.finflow.dto.response.LedgerEntryResponse;
import com.finflow.service.LedgerService;
import com.finflow.service.PaymentService;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * Read access to the ledger: a merchant's entries, their balance, and the entries of one payment.
 */
@RestController
@RequestMapping("/api/v1/ledger")
@RequiredArgsConstructor
public class LedgerController {

  private final LedgerService ledgerService;
  private final PaymentService paymentService;

  @GetMapping
  public Page<LedgerEntryResponse> list(
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
          Pageable pageable,
      Authentication auth) {
    return ledgerService.getLedgerPage(merchantId(auth), pageable).map(LedgerEntryResponse::from);
  }

  @GetMapping("/balance")
  public BalanceResponse balance(Authentication auth) {
    long balance = ledgerService.getBalanceForMerchant(merchantId(auth));
    return new BalanceResponse(balance, "USD");
  }

  @GetMapping("/{paymentId}")
  public List<LedgerEntryResponse> byPayment(@PathVariable UUID paymentId, Authentication auth) {
    // Ownership check: getPayment throws 404 if payment doesn't belong to this merchant
    paymentService.getPayment(merchantId(auth), paymentId);
    return ledgerService.getEntriesForPayment(paymentId).stream()
        .map(LedgerEntryResponse::from)
        .toList();
  }

  private UUID merchantId(Authentication auth) {
    return (UUID) auth.getPrincipal();
  }

  record BalanceResponse(long balanceCents, String currency) {}
}
