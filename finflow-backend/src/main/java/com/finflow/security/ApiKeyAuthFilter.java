package com.finflow.security;

import com.finflow.domain.entity.ApiKey;
import com.finflow.domain.repository.ApiKeyRepository;
import com.finflow.service.RateLimitService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

@Component
@RequiredArgsConstructor
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    static final String API_KEY_HEADER = "X-API-Key";
    // Prefix length: "pk_live_" (8) + 8 random chars = 16 chars — enough to narrow DB candidates
    private static final int PREFIX_LENGTH = 16;

    private final ApiKeyRepository apiKeyRepository;
    private final PasswordEncoder passwordEncoder;
    private final RateLimitService rateLimitService;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String rawKey = request.getHeader(API_KEY_HEADER);
        if (rawKey == null || rawKey.length() < PREFIX_LENGTH) {
            chain.doFilter(request, response);
            return;
        }

        String prefix = rawKey.substring(0, PREFIX_LENGTH);
        List<ApiKey> candidates = apiKeyRepository.findByPrefixAndActive(prefix, true);

        ApiKey matched = candidates.stream()
                .filter(k -> passwordEncoder.matches(rawKey, k.getKeyHash()))
                .findFirst()
                .orElse(null);

        if (matched == null) {
            sendError(response, 401, "Invalid API key");
            return;
        }

        // Rate limit on payment endpoints only
        if (isPaymentEndpoint(request) && !rateLimitService.isAllowed(matched.getMerchantId(), "payments")) {
            sendError(response, 429, "Rate limit exceeded — 100 requests per minute");
            return;
        }

        // Record usage (save() is transactional in Spring Data)
        matched.setLastUsedAt(Instant.now());
        apiKeyRepository.save(matched);

        var auth = new UsernamePasswordAuthenticationToken(
                matched.getMerchantId(), null,
                List.of(new SimpleGrantedAuthority("ROLE_MERCHANT"))
        );
        SecurityContextHolder.getContext().setAuthentication(auth);
        chain.doFilter(request, response);
    }

    private boolean isPaymentEndpoint(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/api/v1/payments");
    }

    private void sendError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }
}
