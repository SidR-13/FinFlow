package com.finflow.service;

import com.finflow.domain.entity.Merchant;
import com.finflow.domain.entity.WebhookEvent;
import com.finflow.domain.enums.WebhookStatus;
import com.finflow.domain.repository.MerchantRepository;
import com.finflow.domain.repository.WebhookEventRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Service
@Slf4j
public class WebhookService {

    private static final int TIMEOUT_MS = 5_000;
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final WebhookEventRepository webhookEventRepository;
    private final MerchantRepository merchantRepository;
    private final RestClient restClient;

    public WebhookService(WebhookEventRepository webhookEventRepository,
                          MerchantRepository merchantRepository) {
        this.webhookEventRepository = webhookEventRepository;
        this.merchantRepository = merchantRepository;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(TIMEOUT_MS);
        factory.setReadTimeout(TIMEOUT_MS);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /**
     * Attempts delivery of a single webhook event. Updates the event's status in the DB.
     * Returns true if the endpoint responded with 2xx, false otherwise.
     * The retry scheduler owns backoff logic; this method only performs one attempt.
     */
    @Transactional
    public boolean deliver(WebhookEvent event) {
        Optional<Merchant> merchantOpt = merchantRepository.findById(event.getMerchantId());
        if (merchantOpt.isEmpty()) {
            markDelivered(event); // merchant deleted — no point retrying
            return true;
        }

        Merchant merchant = merchantOpt.get();
        if (merchant.getWebhookUrl() == null || merchant.getWebhookUrl().isBlank()) {
            // Merchant hasn't configured a webhook endpoint; treat as delivered
            markDelivered(event);
            return true;
        }

        String signature = sign(event.getPayload(), merchant.getWebhookSecret());

        try {
            boolean success = Boolean.TRUE.equals(
                restClient.post()
                    .uri(merchant.getWebhookUrl())
                    .header("Content-Type", "application/json")
                    .header("X-FinFlow-Signature", signature)
                    .header("X-FinFlow-Event", event.getEventType())
                    .header("X-FinFlow-Delivery", event.getId().toString())
                    .body(event.getPayload())
                    .exchange((req, res) -> res.getStatusCode().is2xxSuccessful())
            );

            if (success) {
                markDelivered(event);
            }
            return success;

        } catch (Exception ex) {
            log.warn("Webhook delivery failed for event {}: {}", event.getId(), ex.getMessage());
            return false;
        }
    }

    /**
     * Manual retry triggered by a dashboard user — resets nextRetryAt to now and delegates to deliver().
     */
    @Transactional
    public WebhookEvent manualRetry(UUID merchantId, UUID eventId) {
        WebhookEvent event = webhookEventRepository.findByIdAndMerchantId(eventId, merchantId)
                .orElseThrow(() -> new IllegalArgumentException("Webhook event not found: " + eventId));

        if (event.getStatus() == WebhookStatus.DELIVERED) {
            return event; // idempotent: already delivered
        }

        deliver(event);
        return webhookEventRepository.findById(eventId).orElseThrow();
    }

    private void markDelivered(WebhookEvent event) {
        event.setStatus(WebhookStatus.DELIVERED);
        webhookEventRepository.save(event);
    }

    private String sign(String payload, String secret) {
        if (secret == null || secret.isBlank()) {
            return "sha256=unsigned";
        }
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] hash = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return "sha256=" + HexFormat.of().formatHex(hash);
        } catch (Exception ex) {
            throw new IllegalStateException("HMAC-SHA256 signing failed", ex);
        }
    }
}
