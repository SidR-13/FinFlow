package com.finflow.service;

import com.finflow.config.AppProperties;
import com.finflow.domain.Timestamps;
import com.finflow.domain.entity.WebhookEvent;
import com.finflow.domain.enums.WebhookStatus;
import com.finflow.domain.repository.WebhookEventRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Sends due webhook events, one after another, every 10 seconds, and decides what happens after a
 * failure: retry later with the configured delay, or dead-letter once the delays run out. Each
 * event is claimed in the database just before it is sent, so two application instances cannot send
 * the same event at the same time. Delivery is at least once: an instance that dies before saving
 * the outcome leaves the event to be sent again.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class WebhookRetryScheduler {

  private final WebhookEventRepository webhookEventRepository;
  private final WebhookService webhookService;
  private final AppProperties props;

  /**
   * Polls every 10 seconds for webhook events that are due. A PENDING event is a first attempt
   * (queued with {@code nextRetryAt = now}); a FAILED event is a retry whose delay has passed.
   *
   * <p>Events are sent one at a time, so a slow endpoint delays the ones behind it.
   */
  @Scheduled(fixedDelayString = "${app.webhook.scheduler-interval-ms:10000}")
  public void processDueEvents() {
    List<WebhookStatus> actionable = List.of(WebhookStatus.PENDING, WebhookStatus.FAILED);
    List<WebhookEvent> due = webhookEventRepository.findDueForDelivery(actionable, Instant.now());

    if (due.isEmpty()) return;

    log.debug("Webhook scheduler: {} event(s) due for delivery", due.size());

    for (WebhookEvent candidate : due) {
      UUID id = candidate.getId();
      // Claimed one at a time, just before sending, so a lease covers a single delivery.
      if (webhookEventRepository.claimDue(id, Instant.now(), WebhookService.CLAIM_LEASE_SECONDS)
          == 0) {
        continue; // another instance has it, or has dealt with it since the query above
      }
      try {
        webhookEventRepository.findById(id).ifPresent(this::attempt);
      } finally {
        // After the outcome is saved, so nobody else can see the event as still due.
        webhookEventRepository.release(id);
      }
    }
  }

  private void attempt(WebhookEvent event) {
    try {
      boolean delivered = webhookService.deliver(event);
      if (!delivered) {
        scheduleRetry(event);
      }
    } catch (Exception ex) {
      log.error("Unexpected error processing webhook event {}: {}", event.getId(), ex.getMessage());
      scheduleRetry(event);
    }
  }

  private void scheduleRetry(WebhookEvent event) {
    List<Integer> delays = props.getWebhook().getRetryDelaysMinutes();
    int attemptsMade = event.getAttempts() + 1;

    event.setAttempts(attemptsMade);

    // One first attempt plus one retry per configured delay.
    if (attemptsMade > delays.size()) {
      event.setStatus(WebhookStatus.DEAD_LETTER);
      log.warn("Webhook event {} dead-lettered after {} attempts", event.getId(), attemptsMade);
    } else {
      int delayMinutes = delays.get(attemptsMade - 1);
      event.setStatus(WebhookStatus.FAILED);
      event.setNextRetryAt(Timestamps.now().plus(delayMinutes, ChronoUnit.MINUTES));
      log.debug(
          "Webhook event {} retry {} scheduled in {} min",
          event.getId(),
          attemptsMade,
          delayMinutes);
    }

    webhookEventRepository.save(event);
  }
}
