package com.stockflow.identity.internal;

record TokenResponse(String accessToken, String tokenType, long expiresIn) {

    static TokenResponse from(AuthService.Session session) {
        return new TokenResponse(session.accessToken(), "Bearer", session.expiresInSeconds());
    }
}
