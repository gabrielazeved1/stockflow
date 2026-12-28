package com.stockflow.identity.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record CreateUserRequest(
        @Schema(description = "Nome completo", example = "Ana Souza")
        @NotBlank @Size(max = 120) String name,
        @Schema(description = "E-mail de acesso, único no sistema", example = "ana.souza@stockflow.example")
        @NotBlank @Email @Size(max = 254) String email,
        @Schema(description = "Perfil de acesso", example = "MANAGER")
        @NotNull Role role,
        @Schema(description = "Senha inicial, de 10 caracteres a 72 bytes", example = "SenhaDeExemplo#2026")
        @ValidPassword String password) {

    // espaços nas pontas são ignorados, então precisam sair antes da validação
    CreateUserRequest {
        name = name == null ? null : name.trim();
        email = email == null ? null : email.trim();
    }
}
