package com.finflow.controller;

import com.finflow.domain.enums.PaymentStatus;
import com.finflow.dto.response.MetricsOverviewResponse;
import com.finflow.service.LedgerService;
import com.finflow.service.PaymentService;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Dashboard counters, as one response and as a server-sent event stream. A stream pushes every 5
 * seconds and ends after 5 minutes (60 pushes) or when the token that opened it expires; the
 * browser then reconnects.
 */
@RestController
@RequestMapping("/api/v1/metrics")
@RequiredArgsConstructor
public class MetricsController {

  private static final int FRAUD_ALERT_THRESHOLD = 50;
  private static final long SSE_TIMEOUT_MS = 300_000L; // 5 minutes
  private static final int SSE_INTERVAL_MS = 5_000; // push every 5 seconds
  private static final int SSE_MAX_PUSHES = 60; // 60 × 5s = 5 min max

  private final PaymentService paymentService;
  private final LedgerService ledgerService;

  @GetMapping("/overview")
  public MetricsOverviewResponse overview(Authentication auth) {
    return buildMetrics(merchantId(auth));
  }

  @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public SseEmitter stream(Authentication auth) {
    UUID merchantId = merchantId(auth);
    // The token was checked when the stream opened; nothing checks it again. Null for API keys.
    Instant validUntil = auth.getDetails() instanceof Instant expiry ? expiry : null;
    SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);

    Thread.ofVirtual()
        .start(
            () -> {
              try {
                for (int i = 0; i < SSE_MAX_PUSHES; i++) {
                  long wait = SSE_INTERVAL_MS;
                  if (validUntil != null) {
                    wait = Math.min(wait, Duration.between(Instant.now(), validUntil).toMillis());
                  }
                  Thread.sleep(Math.max(wait, 0));
                  if (validUntil != null && !Instant.now().isBefore(validUntil)) {
                    break;
                  }
                  emitter.send(
                      SseEmitter.event()
                          .name("metrics")
                          .data(buildMetrics(merchantId), MediaType.APPLICATION_JSON));
                }
                emitter.complete();
              } catch (IOException clientGone) {
                // The normal end of a stream: the browser left. The container completes the
                // request.
              } catch (Exception ex) {
                emitter.completeWithError(ex);
              }
            });

    return emitter;
  }

  private MetricsOverviewResponse buildMetrics(UUID merchantId) {
    long totalVolume = paymentService.sumChargedVolume(merchantId);
    long succeeded =
        paymentService.countByStatus(merchantId, PaymentStatus.SUCCEEDED)
            + paymentService.countByStatus(merchantId, PaymentStatus.PARTIALLY_REFUNDED);
    long failed = paymentService.countByStatus(merchantId, PaymentStatus.FAILED);
    long total = paymentService.countAll(merchantId);
    long fraudAlerts = paymentService.countFraudAlerts(merchantId, FRAUD_ALERT_THRESHOLD);
    long balance = ledgerService.getBalanceForMerchant(merchantId);
    long refunded = paymentService.countByStatus(merchantId, PaymentStatus.REFUNDED);
    // A refund does not mean the attempt failed, so refunded payments count towards success.
    double successRate = total > 0 ? (double) (succeeded + refunded) / total * 100.0 : 0.0;

    return new MetricsOverviewResponse(
        totalVolume,
        succeeded,
        failed,
        total,
        successRate,
        fraudAlerts,
        balance,
        refunded,
        paymentService.sumRefunded(merchantId));
  }

  private UUID merchantId(Authentication auth) {
    return (UUID) auth.getPrincipal();
  }
}
