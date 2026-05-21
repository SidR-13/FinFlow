package com.finflow.domain.repository;

import com.finflow.domain.entity.WebhookEvent;
import com.finflow.domain.enums.WebhookStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {

    Page<WebhookEvent> findByMerchantIdOrderByCreatedAtDesc(UUID merchantId, Pageable pageable);

    List<WebhookEvent> findByPaymentId(UUID paymentId);

    Optional<WebhookEvent> findByIdAndMerchantId(UUID id, UUID merchantId);

    // Scheduler query: find events due for retry
    List<WebhookEvent> findByStatusAndNextRetryAtBefore(WebhookStatus status, Instant now);
}
