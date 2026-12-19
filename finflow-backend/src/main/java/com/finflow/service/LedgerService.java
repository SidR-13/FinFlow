package com.finflow.service;

import com.finflow.domain.entity.LedgerEntry;
import com.finflow.domain.enums.AccountType;
import com.finflow.domain.enums.EntryType;
import com.finflow.domain.repository.LedgerEntryRepository;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes and reads the double-entry ledger. Every movement of money is exactly two entries, a debit
 * and a credit of the same amount, and the write methods require an open transaction ({@code
 * Propagation.MANDATORY}) so that entries can never be saved without their payment or refund and
 * always roll back with it.
 */
@Service
@RequiredArgsConstructor
public class LedgerService {

  private final LedgerEntryRepository ledgerEntryRepository;

  /**
   * Records a successful payment as two ledger rows: a DEBIT to RECEIVABLE (money owed by the
   * customer) and a CREDIT to REVENUE (income recognised by the merchant).
   *
   * <p>Must run inside an existing transaction ({@code Propagation.MANDATORY}). The caller's
   * transaction is what makes the pair atomic: both rows are saved with the payment, or neither is.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void recordPayment(UUID paymentId, long amountCents, String currency) {
    LedgerEntry debit =
        LedgerEntry.builder()
            .paymentId(paymentId)
            .accountType(AccountType.RECEIVABLE)
            .entryType(EntryType.DEBIT)
            .amount(amountCents)
            .currency(currency)
            .description("Payment received")
            .build();

    LedgerEntry credit =
        LedgerEntry.builder()
            .paymentId(paymentId)
            .accountType(AccountType.REVENUE)
            .entryType(EntryType.CREDIT)
            .amount(amountCents)
            .currency(currency)
            .description("Revenue recognised")
            .build();

    ledgerEntryRepository.saveAll(List.of(debit, credit));
  }

  /**
   * Records a refund as two ledger rows: a DEBIT to REFUND (the cost of the refund) and a CREDIT to
   * RECEIVABLE (which reduces what is still owed). Like {@link #recordPayment}, it must run inside
   * the refund's transaction.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void recordRefund(UUID paymentId, long amountCents, String currency) {
    LedgerEntry debit =
        LedgerEntry.builder()
            .paymentId(paymentId)
            .accountType(AccountType.REFUND)
            .entryType(EntryType.DEBIT)
            .amount(amountCents)
            .currency(currency)
            .description("Refund issued")
            .build();

    LedgerEntry credit =
        LedgerEntry.builder()
            .paymentId(paymentId)
            .accountType(AccountType.RECEIVABLE)
            .entryType(EntryType.CREDIT)
            .amount(amountCents)
            .currency(currency)
            .description("Receivable reversed")
            .build();

    ledgerEntryRepository.saveAll(List.of(debit, credit));
  }

  public List<LedgerEntry> getEntriesForPayment(UUID paymentId) {
    return ledgerEntryRepository.findByPaymentId(paymentId);
  }

  public Page<LedgerEntry> getLedgerPage(UUID merchantId, Pageable pageable) {
    return ledgerEntryRepository.findByMerchantId(merchantId, pageable);
  }

  public long getBalanceForMerchant(UUID merchantId) {
    return ledgerEntryRepository.calculateBalanceByMerchant(merchantId);
  }
}
