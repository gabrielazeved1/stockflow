package com.stockflow.identity.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class RefreshTokens {

    private static final int TOKEN_BYTES = 32;

    private final JdbcClient jdbc;
    private final JwtProperties properties;
    private final SecureRandom random = new SecureRandom();

    RefreshTokens(JdbcClient jdbc, JwtProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    // o valor em claro só existe na resposta, o banco guarda apenas o sha-256
    String issue(long userId) {
        var bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        var token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.sql("""
                INSERT INTO refresh_tokens (user_id, token_hash, expires_at)
                VALUES (:userId, :hash, now() + make_interval(secs => :seconds))
                """)
                .param("userId", userId)
                .param("hash", hash(token))
                .param("seconds", properties.refreshTtl().toSeconds())
                .update();
        return token;
    }

    // o where torna conferir e revogar um passo só, de duas chamadas simultâneas só uma consome o token (research R3)
    Optional<Long> consume(String token) {
        return jdbc.sql("""
                UPDATE refresh_tokens SET revoked_at = now()
                WHERE token_hash = :hash AND revoked_at IS NULL AND expires_at > now()
                RETURNING user_id
                """)
                .param("hash", hash(token))
                .query(Long.class)
                .optional();
    }

    // token revogado e ainda dentro da validade indica reuso, o já expirado é só uma sessão velha
    Optional<Long> ownerOfRevokedLiveToken(String token) {
        return jdbc.sql("""
                SELECT user_id FROM refresh_tokens
                WHERE token_hash = :hash AND revoked_at IS NOT NULL AND expires_at > now()
                """)
                .param("hash", hash(token))
                .query(Long.class)
                .optional();
    }

    void revoke(String token) {
        jdbc.sql("UPDATE refresh_tokens SET revoked_at = now() WHERE token_hash = :hash AND revoked_at IS NULL")
                .param("hash", hash(token))
                .update();
    }

    void revokeAllOf(long userId) {
        jdbc.sql("UPDATE refresh_tokens SET revoked_at = now() WHERE user_id = :userId AND revoked_at IS NULL")
                .param("userId", userId)
                .update();
    }

    static String hash(String token) {
        try {
            var digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("sha-256 indisponível na jvm", ex);
        }
    }
}
