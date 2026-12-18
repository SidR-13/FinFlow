package com.finflow.service;

import com.finflow.domain.entity.Merchant;
import com.finflow.domain.repository.MerchantRepository;
import com.finflow.exception.MerchantNotFoundException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Registers merchants (bcrypt-hashed passwords) and updates their webhook URL and secret. */
@Service
@RequiredArgsConstructor
public class MerchantService {

  private final MerchantRepository merchantRepository;
  private final PasswordEncoder passwordEncoder;

  @Transactional
  public Merchant register(String name, String email, String rawPassword) {
    if (merchantRepository.existsByEmail(email)) {
      throw new IllegalArgumentException("Email already registered: " + email);
    }
    Merchant merchant =
        Merchant.builder()
            .name(name)
            .email(email)
            .passwordHash(passwordEncoder.encode(rawPassword))
            .active(true)
            .build();
    return merchantRepository.save(merchant);
  }

  @Transactional(readOnly = true)
  public Merchant findById(UUID merchantId) {
    return merchantRepository
        .findById(merchantId)
        .orElseThrow(() -> new MerchantNotFoundException(merchantId));
  }

  @Transactional(readOnly = true)
  public Merchant findByEmail(String email) {
    return merchantRepository
        .findByEmail(email)
        .orElseThrow(() -> new MerchantNotFoundException(email));
  }

  @Transactional
  public Merchant updateWebhookConfig(UUID merchantId, String webhookUrl, String webhookSecret) {
    Merchant merchant = findById(merchantId);
    merchant.setWebhookUrl(webhookUrl);
    merchant.setWebhookSecret(webhookSecret);
    return merchantRepository.save(merchant);
  }
}
