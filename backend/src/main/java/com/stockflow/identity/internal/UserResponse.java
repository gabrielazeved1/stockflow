package com.stockflow.identity.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

record UserResponse(
        @Schema(description = "Identificador do usuário", example = "7") Long id,
        @Schema(description = "Nome completo", example = "Ana Souza") String name,
        @Schema(description = "E-mail de acesso", example = "ana.souza@stockflow.example") String email,
        @Schema(description = "Perfil de acesso", example = "MANAGER") Role role,
        @Schema(description = "Se o usuário pode entrar no sistema", example = "true") boolean active,
        @Schema(description = "Quando foi cadastrado", example = "2026-12-26T12:00:00Z") Instant createdAt,
        @Schema(description = "Última alteração", example = "2026-12-26T12:00:00Z") Instant updatedAt,
        @Schema(description = "Versão do registro, enviada nas edições", example = "0") long version) {

    static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getName(), user.getEmail(), user.getRole(), user.isActive(),
                user.getCreatedAt(), user.getUpdatedAt(), user.getVersion());
    }
}
