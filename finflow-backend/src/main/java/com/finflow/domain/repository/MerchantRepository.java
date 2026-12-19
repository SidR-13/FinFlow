package com.finflow.domain.repository;

import com.finflow.domain.entity.Merchant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Database access for merchants. */
public interface MerchantRepository extends JpaRepository<Merchant, UUID> {

  Optional<Merchant> findByEmail(String email);

  boolean existsByEmail(String email);
}
