package com.stockflow.identity.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record LoginRequest(
        @Schema(description = "E-mail cadastrado do usuário", example = "ana.souza@stockflow.example")
        @NotBlank @Email @Size(max = 254) String email,
        @Schema(description = "Senha do usuário", example = "SenhaDeExemplo#2026")
        @NotBlank String password) {

    // espaços nas pontas são ignorados, então precisam sair antes da validação
    LoginRequest {
        email = email == null ? null : email.trim();
    }
}
