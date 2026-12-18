package com.finflow.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Request body to create a payment. The amount is in cents (a whole number, to avoid rounding). */
public record PaymentRequest(
    @NotNull @Min(1) Long amount, // BIGINT cents, minimum 1 cent
    @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
    @Size(max = 500) String description,
    String metadata // raw JSON string, optional
    ) {}
