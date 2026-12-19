package com.finflow.controller;

import com.finflow.dto.response.ApiKeyResponse;
import com.finflow.service.ApiKeyService;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * Creates, lists and revokes the signed-in merchant's API keys. The raw key is returned only by the
 * call that creates it; only a bcrypt hash and a 16-character prefix are stored.
 */
@RestController
@RequestMapping("/api/v1/keys")
@RequiredArgsConstructor
public class ApiKeyController {

  private final ApiKeyService apiKeyService;

  @PostMapping
  public ResponseEntity<ApiKeyResponse.Created> generate(Authentication auth) {
    ApiKeyService.GeneratedKey generated = apiKeyService.generateKey(merchantId(auth));
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(ApiKeyResponse.Created.from(generated.apiKey(), generated.rawKey()));
  }

  @GetMapping
  public List<ApiKeyResponse> list(Authentication auth) {
    return apiKeyService.listKeys(merchantId(auth)).stream().map(ApiKeyResponse::from).toList();
  }

  @DeleteMapping("/{id}")
  public ResponseEntity<Void> revoke(@PathVariable UUID id, Authentication auth) {
    apiKeyService.revokeKey(merchantId(auth), id);
    return ResponseEntity.noContent().build();
  }

  private UUID merchantId(Authentication auth) {
    return (UUID) auth.getPrincipal();
  }
}
