package com.finflow.controller;

import com.finflow.dto.request.LoginRequest;
import com.finflow.dto.request.RegisterRequest;
import com.finflow.dto.response.TokenResponse;
import com.finflow.domain.entity.Merchant;
import com.finflow.exception.MerchantNotFoundException;
import com.finflow.security.JwtTokenProvider;
import com.finflow.service.MerchantService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final MerchantService merchantService;
    private final JwtTokenProvider jwtTokenProvider;
    private final PasswordEncoder passwordEncoder;

    @PostMapping("/register")
    public ResponseEntity<TokenResponse> register(@Valid @RequestBody RegisterRequest request) {
        Merchant merchant = merchantService.register(request.name(), request.email(), request.password());
        String token = jwtTokenProvider.generate(merchant.getId(), merchant.getEmail());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new TokenResponse(token, merchant.getId(), merchant.getEmail(), merchant.getName()));
    }

    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        Merchant merchant;
        try {
            merchant = merchantService.findByEmail(request.email());
        } catch (MerchantNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }
        if (!passwordEncoder.matches(request.password(), merchant.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }
        String token = jwtTokenProvider.generate(merchant.getId(), merchant.getEmail());
        return ResponseEntity.ok(
                new TokenResponse(token, merchant.getId(), merchant.getEmail(), merchant.getName()));
    }
}
