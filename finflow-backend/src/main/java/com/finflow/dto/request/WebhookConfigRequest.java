package com.finflow.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.net.URL;

public record WebhookConfigRequest(
        @NotBlank String webhookUrl,
        @NotBlank @Size(min = 16, max = 256) String webhookSecret
) {}
