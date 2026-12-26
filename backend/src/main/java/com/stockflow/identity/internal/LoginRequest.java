package com.stockflow.identity.internal;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record LoginRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank String password) {

    // espaços nas pontas são ignorados, então precisam sair antes da validação
    LoginRequest {
        email = email == null ? null : email.trim();
    }
}
