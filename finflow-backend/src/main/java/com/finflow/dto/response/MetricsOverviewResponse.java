package com.finflow.dto.response;

public record MetricsOverviewResponse(
        long totalVolumeCents,
        long successfulPayments,
        long failedPayments,
        long totalPayments,
        double successRate,
        long fraudAlerts,
        long balanceCents
) {}
