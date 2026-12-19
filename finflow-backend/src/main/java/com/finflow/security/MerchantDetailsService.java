package com.finflow.security;

import com.finflow.domain.entity.Merchant;
import com.finflow.domain.repository.MerchantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/** Loads a merchant by email for password login. */
@Service
@RequiredArgsConstructor
public class MerchantDetailsService implements UserDetailsService {

  private final MerchantRepository merchantRepository;

  @Override
  public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
    Merchant merchant =
        merchantRepository
            .findByEmail(email)
            .orElseThrow(() -> new UsernameNotFoundException("Merchant not found: " + email));
    return new MerchantDetails(merchant.getId(), merchant.getEmail(), merchant.getPasswordHash());
  }
}
