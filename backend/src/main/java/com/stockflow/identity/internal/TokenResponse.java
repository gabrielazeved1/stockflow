package com.stockflow.identity.internal;

import io.swagger.v3.oas.annotations.media.Schema;

record TokenResponse(
        @Schema(description = "Token de acesso (JWT) para o cabeçalho Authorization",
                example = "eyJhbGciOiJIUzI1NiJ9.exemplo.assinatura") String accessToken,
        @Schema(description = "Esquema do cabeçalho Authorization", example = "Bearer") String tokenType,
        @Schema(description = "Validade do token de acesso, em segundos", example = "900") long expiresIn) {

    static TokenResponse from(AuthService.Session session) {
        return new TokenResponse(session.accessToken(), "Bearer", session.expiresInSeconds());
    }
}
