package com.stockflow.identity.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

record ChangePasswordRequest(
        @Schema(description = "Senha atual do usuário", example = "SenhaAtual#2026")
        @NotBlank String currentPassword,
        @Schema(description = "Nova senha, de 10 caracteres a 72 bytes", example = "NovaSenha#2027")
        @ValidPassword String newPassword) {
}
