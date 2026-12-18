package com.finflow.controller;

import com.finflow.domain.repository.WebhookEventRepository;
import com.finflow.dto.request.WebhookConfigRequest;
import com.finflow.dto.response.WebhookEventResponse;
import com.finflow.service.MerchantService;
import com.finflow.service.WebhookService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * Webhook settings and event history for the signed-in merchant, and a manual retry of one event.
 */
@RestController
@RequestMapping("/api/v1/webhooks")
@RequiredArgsConstructor
public class WebhookController {

  private final MerchantService merchantService;
  private final WebhookService webhookService;
  private final WebhookEventRepository webhookEventRepository;

  @PostMapping("/config")
  public ResponseEntity<ConfigResponse> updateConfig(
      @Valid @RequestBody WebhookConfigRequest request, Authentication auth) {
    UUID merchantId = merchantId(auth);
    merchantService.updateWebhookConfig(merchantId, request.webhookUrl(), request.webhookSecret());
    return ResponseEntity.ok(
        new ConfigResponse(request.webhookUrl(), "Webhook configuration updated"));
  }

  @GetMapping("/events")
  public Page<WebhookEventResponse> listEvents(
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
          Pageable pageable,
      Authentication auth) {
    return webhookEventRepository
        .findByMerchantIdOrderByCreatedAtDesc(merchantId(auth), pageable)
        .map(WebhookEventResponse::from);
  }

  @PostMapping("/events/{id}/retry")
  public WebhookEventResponse retry(@PathVariable UUID id, Authentication auth) {
    return WebhookEventResponse.from(webhookService.manualRetry(merchantId(auth), id));
  }

  private UUID merchantId(Authentication auth) {
    return (UUID) auth.getPrincipal();
  }

  record ConfigResponse(String webhookUrl, String message) {}
}
