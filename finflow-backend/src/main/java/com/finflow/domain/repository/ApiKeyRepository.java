package com.finflow.domain.repository;

import com.finflow.domain.entity.ApiKey;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiKeyRepository extends JpaRepository<ApiKey, UUID> {

    // Lookup flow: client sends full key → extract prefix → find candidates → bcrypt verify
    List<ApiKey> findByPrefixAndActive(String prefix, boolean active);

    List<ApiKey> findByMerchantIdOrderByCreatedAtDesc(UUID merchantId);

    Optional<ApiKey> findByIdAndMerchantId(UUID id, UUID merchantId);
}
