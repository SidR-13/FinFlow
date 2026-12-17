package com.finflow.service;

import com.finflow.domain.entity.Merchant;
import com.finflow.domain.entity.WebhookEvent;
import com.finflow.domain.enums.WebhookStatus;
import com.finflow.domain.repository.MerchantRepository;
import com.finflow.domain.repository.WebhookEventRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Service
@Slf4j
public class WebhookService {

    // Limit on a whole call: connecting, sending and waiting for the answer. It must stay well below
    // CLAIM_LEASE_SECONDS, or a second sender could take over an event that is still being sent.
    static final Duration CALL_TIMEOUT = Duration.ofSeconds(5);
    // How long a claim lasts if its owner dies.
    static final int CLAIM_LEASE_SECONDS = 60;
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final WebhookEventRepository webhookEventRepository;
    private final MerchantRepository merchantRepository;
    private final RestClient restClient;

    public WebhookService(WebhookEventRepository webhookEventRepository,
                          MerchantRepository merchantRepository) {
        this.webhookEventRepository = webhookEventRepository;
        this.merchantRepository = merchantRepository;

        // The JDK client, because its timeout covers the whole call. HttpURLConnection's read timeout
        // starts again on every read, so a slowly answering endpoint had no overall limit.
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CALL_TIMEOUT)
                .build());
        factory.setReadTimeout(CALL_TIMEOUT);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /**
     * Attempts delivery of a single webhook event. Updates the event's status in the DB.
     * Returns true if the endpoint responded with 2xx, false otherwise.
     * The retry scheduler owns backoff logic; this method only performs one attempt.
     * The caller must hold the event's claim. No transaction is open while the endpoint is called.
     */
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
     * Manual retry triggered by a dashboard user: one delivery attempt now. If the event is already
     * delivered, or another sender has claimed it, nothing is sent and its current state is returned.
     */
    public WebhookEvent manualRetry(UUID merchantId, UUID eventId) {
        webhookEventRepository.findByIdAndMerchantId(eventId, merchantId)
                .orElseThrow(() -> new IllegalArgumentException("Webhook event not found: " + eventId));

        if (webhookEventRepository.claimForManualRetry(eventId, CLAIM_LEASE_SECONDS) == 0) {
            return webhookEventRepository.findById(eventId).orElseThrow();
        }
        try {
            // Read again: the claim cleared the persistence context, and the row may have changed.
            deliver(webhookEventRepository.findById(eventId).orElseThrow());
        } finally {
            webhookEventRepository.release(eventId);
        }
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
