package com.finflow.dto.response;

/** The dashboard's counters. Volume is counted before refunds. */
public record MetricsOverviewResponse(
    long totalVolumeCents, // before refunds
    long successfulPayments, // succeeded, including partially refunded
    long failedPayments,
    long totalPayments,
    double successRate,
    long fraudAlerts,
    long balanceCents,
    long refundedPayments, // fully refunded
    long refundedCents // money returned, partial refunds included
    ) {}
