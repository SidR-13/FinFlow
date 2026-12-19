package com.finflow.security;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * The merchant as Spring Security sees them during a password login: id, email and password hash.
 */
public class MerchantDetails implements UserDetails {

  @Getter private final UUID merchantId;
  private final String email;
  private final String passwordHash;

  public MerchantDetails(UUID merchantId, String email, String passwordHash) {
    this.merchantId = merchantId;
    this.email = email;
    this.passwordHash = passwordHash;
  }

  @Override
  public Collection<? extends GrantedAuthority> getAuthorities() {
    return List.of(new SimpleGrantedAuthority("ROLE_MERCHANT"));
  }

  @Override
  public String getPassword() {
    return passwordHash;
  }

  @Override
  public String getUsername() {
    return email;
  }

  @Override
  public boolean isEnabled() {
    return true;
  }
}
