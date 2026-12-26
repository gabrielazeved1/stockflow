package com.stockflow.identity.internal;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    record Session(String accessToken, long expiresInSeconds, String refreshToken) {
    }

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AccessTokens accessTokens;
    private final RefreshTokens refreshTokens;
    private final String unknownUserHash;

    AuthService(UserRepository users, PasswordEncoder passwordEncoder, AccessTokens accessTokens,
            RefreshTokens refreshTokens) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.accessTokens = accessTokens;
        this.refreshTokens = refreshTokens;
        this.unknownUserHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    // sempre compara a senha, mesmo sem usuário ou com conta inativa, para o tempo de resposta não denunciar a conta
    Session login(String email, String password) {
        var user = users.findByEmailIgnoreCase(email).orElse(null);
        var hash = user != null ? user.getPasswordHash() : unknownUserHash;
        var passwordMatches = passwordEncoder.matches(password, hash);
        if (user == null || !passwordMatches || !user.isActive()) {
            throw new InvalidCredentialsException();
        }
        return startSession(user.getId());
    }

    // noRollbackFor para a revogação em massa do reuso sobreviver ao 401 (research R3)
    @Transactional(noRollbackFor = InvalidCredentialsException.class)
    Session refresh(String token) {
        if (token == null || token.isBlank()) {
            throw new InvalidCredentialsException();
        }
        var userId = refreshTokens.consume(token);
        if (userId.isEmpty()) {
            refreshTokens.ownerOfRevokedLiveToken(token).ifPresent(this::revokeSessionsAfterReuse);
            throw new InvalidCredentialsException();
        }
        // a credencial já foi consumida acima, então um usuário desativado não renova nem reaproveita a sessão
        var active = users.findById(userId.get()).filter(User::isActive).isPresent();
        if (!active) {
            throw new InvalidCredentialsException();
        }
        return startSession(userId.get());
    }

    void logout(String token) {
        if (token != null && !token.isBlank()) {
            refreshTokens.revoke(token);
        }
    }

    private void revokeSessionsAfterReuse(long userId) {
        refreshTokens.revokeAllOf(userId);
        log.warn("credencial de renovação reutilizada, sessões do usuário {} revogadas", userId);
    }

    private Session startSession(long userId) {
        return new Session(accessTokens.issue(userId), accessTokens.ttlSeconds(), refreshTokens.issue(userId));
    }
}
