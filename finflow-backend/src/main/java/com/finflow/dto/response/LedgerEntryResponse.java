package com.finflow.dto.response;

import com.finflow.domain.entity.LedgerEntry;
import com.finflow.domain.enums.AccountType;
import com.finflow.domain.enums.EntryType;

import java.time.Instant;
import java.util.UUID;

public record LedgerEntryResponse(
        UUID id,
        UUID paymentId,
        AccountType accountType,
        EntryType entryType,
        long amount,
        String currency,
        String description,
        Instant createdAt
) {
    public static LedgerEntryResponse from(LedgerEntry e) {
        return new LedgerEntryResponse(
                e.getId(),
                e.getPaymentId(),
                e.getAccountType(),
                e.getEntryType(),
                e.getAmount(),
                e.getCurrency(),
                e.getDescription(),
                e.getCreatedAt()
        );
    }
}
