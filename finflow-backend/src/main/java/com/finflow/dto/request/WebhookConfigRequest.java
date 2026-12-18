package com.finflow.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;


public record WebhookConfigRequest(
        @NotBlank String webhookUrl,
        @NotBlank @Size(min = 16, max = 256) String webhookSecret
) {}
