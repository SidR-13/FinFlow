package com.finflow.service;

import com.finflow.domain.entity.LedgerEntry;
import com.finflow.domain.enums.AccountType;
import com.finflow.domain.enums.EntryType;
import com.finflow.domain.repository.LedgerEntryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LedgerService {

    private final LedgerEntryRepository ledgerEntryRepository;

    /**
     * Records a successful payment as two ledger rows (double-entry):
     *   DEBIT  RECEIVABLE — money owed by the customer
     *   CREDIT REVENUE    — income recognised by the merchant
     * Must run inside an existing transaction (Propagation.MANDATORY).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordPayment(UUID paymentId, long amountCents, String currency) {
        LedgerEntry debit = LedgerEntry.builder()
                .paymentId(paymentId)
                .accountType(AccountType.RECEIVABLE)
                .entryType(EntryType.DEBIT)
                .amount(amountCents)
                .currency(currency)
                .description("Payment received")
                .build();

        LedgerEntry credit = LedgerEntry.builder()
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
     * Records a refund reversal as two ledger rows:
     *   DEBIT  REFUND     — cost of the refund
     *   CREDIT RECEIVABLE — reduces the outstanding receivable
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordRefund(UUID paymentId, long amountCents, String currency) {
        LedgerEntry debit = LedgerEntry.builder()
                .paymentId(paymentId)
                .accountType(AccountType.REFUND)
                .entryType(EntryType.DEBIT)
                .amount(amountCents)
                .currency(currency)
                .description("Refund issued")
                .build();

        LedgerEntry credit = LedgerEntry.builder()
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
