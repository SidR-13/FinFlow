package com.finflow.domain.repository;

import com.finflow.domain.entity.WebhookEvent;
import com.finflow.domain.enums.WebhookStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {

    Page<WebhookEvent> findByMerchantIdOrderByCreatedAtDesc(UUID merchantId, Pageable pageable);

    List<WebhookEvent> findByPaymentId(UUID paymentId);

    Optional<WebhookEvent> findByIdAndMerchantId(UUID id, UUID merchantId);

    // Scheduler: pick up all PENDING + FAILED events whose retry window has elapsed
    @Query("SELECT w FROM WebhookEvent w WHERE w.status IN :statuses AND w.nextRetryAt <= :now")
    List<WebhookEvent> findDueForDelivery(@Param("statuses") List<WebhookStatus> statuses,
                                          @Param("now") Instant now);
}
