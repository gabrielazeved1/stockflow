package com.stockflow.support;

import com.stockflow.support.TestUsers.TestUser;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

// assina acessos com a chave da execução para os testes não passarem pelo login (research R8)
public class TestTokens {

    private static final Duration ACCESS_TTL = Duration.ofMinutes(15);

    private final JwtEncoder encoder;

    public TestTokens(String secret) {
        var key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        this.encoder = NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
    }

    public RequestPostProcessor bearer(TestUser user) {
        var header = header(user);
        return request -> {
            request.addHeader(HttpHeaders.AUTHORIZATION, header);
            return request;
        };
    }

    public String header(TestUser user) {
        return header(user.id());
    }

    public String header(long userId) {
        return headerForSubject(Long.toString(userId));
    }

    public String headerForSubject(String subject) {
        return "Bearer " + sign(subject, Instant.now().plus(ACCESS_TTL));
    }

    public String expiredHeader(TestUser user) {
        return "Bearer " + sign(Long.toString(user.id()), Instant.now().minusSeconds(5));
    }

    private String sign(String subject, Instant expiresAt) {
        var claims = JwtClaimsSet.builder()
                .subject(subject)
                .issuedAt(Instant.now().minusSeconds(10))
                .expiresAt(expiresAt)
                .id(UUID.randomUUID().toString())
                .build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
