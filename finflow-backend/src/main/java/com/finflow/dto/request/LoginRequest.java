package com.finflow.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/** Request body to log in. */
public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {}
