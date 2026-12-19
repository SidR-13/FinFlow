package com.finflow.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request body to set the merchant's webhook URL and secret. */
public record WebhookConfigRequest(
    @NotBlank String webhookUrl, @NotBlank @Size(min = 16, max = 256) String webhookSecret) {}
