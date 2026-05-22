package com.finflow.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record RefundRequest(
        @NotNull @Min(1) Long amount,      // BIGINT cents
        @Size(max = 500) String reason
) {}
