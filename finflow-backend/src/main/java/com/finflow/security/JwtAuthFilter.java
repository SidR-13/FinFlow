package com.finflow.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates dashboard requests that carry {@code Authorization: Bearer <token>}. It does
 * nothing if {@link ApiKeyAuthFilter} has already authenticated the request. The token's expiry is
 * stored on the authentication so that long-lived responses, such as the metrics stream, can stop
 * when it passes.
 */
@Component
@RequiredArgsConstructor
public class JwtAuthFilter extends OncePerRequestFilter {

  private final JwtTokenProvider jwtProvider;

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    // Skip if already authenticated (API key filter ran first)
    if (SecurityContextHolder.getContext().getAuthentication() != null) {
      chain.doFilter(request, response);
      return;
    }

    String header = request.getHeader("Authorization");
    if (header != null && header.startsWith("Bearer ")) {
      String token = header.substring(7);
      if (jwtProvider.isValid(token)) {
        UUID merchantId = jwtProvider.extractMerchantId(token);
        var auth =
            new UsernamePasswordAuthenticationToken(
                merchantId, null, List.of(new SimpleGrantedAuthority("ROLE_MERCHANT")));
        // For responses that outlive the request: they must stop when the token does.
        auth.setDetails(jwtProvider.extractExpiry(token));
        SecurityContextHolder.getContext().setAuthentication(auth);
      }
    }

    chain.doFilter(request, response);
  }
}
