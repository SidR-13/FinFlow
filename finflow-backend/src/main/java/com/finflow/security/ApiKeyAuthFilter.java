package com.finflow.security;

import com.finflow.domain.Timestamps;
import com.finflow.domain.entity.ApiKey;
import com.finflow.domain.repository.ApiKeyRepository;
import com.finflow.service.RateLimitService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates merchant servers that send {@code X-API-Key}. The first 16 characters of the key
 * find the candidate rows, bcrypt confirms the match ({@link VerifiedKeyCache} remembers a match
 * for a few minutes), and the key row is read from the database on every request, so a revoked key
 * stops working at once. Payment endpoints are also limited per minute here, which means requests
 * sent with a dashboard token are not limited.
 */
@Component
@RequiredArgsConstructor
public class ApiKeyAuthFilter extends OncePerRequestFilter {

  static final String API_KEY_HEADER = "X-API-Key";
  // Prefix length: "pk_live_" (8) + 8 random chars = 16 chars — enough to narrow DB candidates
  private static final int PREFIX_LENGTH = 16;

  private final ApiKeyRepository apiKeyRepository;
  private final VerifiedKeyCache verifiedKeys;
  private final RateLimitService rateLimitService;

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String rawKey = request.getHeader(API_KEY_HEADER);
    if (rawKey == null || rawKey.length() < PREFIX_LENGTH) {
      chain.doFilter(request, response);
      return;
    }

    String prefix = rawKey.substring(0, PREFIX_LENGTH);
    // Only active keys are candidates, and this read happens on every request. That is why revoking
    // a key takes effect at once even though a successful bcrypt check is remembered.
    List<ApiKey> candidates = apiKeyRepository.findByPrefixAndActive(prefix, true);

    ApiKey matched =
        candidates.stream()
            .filter(k -> verifiedKeys.matches(rawKey, k.getKeyHash()))
            .findFirst()
            .orElse(null);

    if (matched == null) {
      sendError(response, 401, "Invalid API key");
      return;
    }

    // The per-minute limit is applied here, and only to API-key requests on payment endpoints.
    // A request sent with a dashboard token never passes through this branch, so it is not limited
    // (a known gap, listed in the README).
    if (isPaymentEndpoint(request)
        && !rateLimitService.isAllowed(matched.getMerchantId(), "payments")) {
      sendError(response, 429, "Rate limit exceeded — 100 requests per minute");
      return;
    }

    // Record usage (save() is transactional in Spring Data)
    matched.setLastUsedAt(Timestamps.now());
    apiKeyRepository.save(matched);

    var auth =
        new UsernamePasswordAuthenticationToken(
            matched.getMerchantId(), null, List.of(new SimpleGrantedAuthority("ROLE_MERCHANT")));
    SecurityContextHolder.getContext().setAuthentication(auth);
    chain.doFilter(request, response);
  }

  private boolean isPaymentEndpoint(HttpServletRequest request) {
    return request.getRequestURI().startsWith("/api/v1/payments");
  }

  private void sendError(HttpServletResponse response, int status, String message)
      throws IOException {
    response.setStatus(status);
    response.setContentType("application/json");
    response.getWriter().write("{\"error\":\"" + message + "\"}");
  }
}
