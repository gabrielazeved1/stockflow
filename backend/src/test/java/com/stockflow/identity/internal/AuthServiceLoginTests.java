package com.stockflow.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestUsers;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;

// o tempo de resposta não pode denunciar se a conta existe ou está inativa (research R2)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuthServiceLoginTests {

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AccessTokens accessTokens;

    @Autowired
    private RefreshTokens refreshTokens;

    @Autowired
    private JdbcClient jdbc;

    private CountingEncoder encoder;
    private AuthService service;
    private TestUsers testUsers;

    @BeforeEach
    void setUp() {
        encoder = new CountingEncoder(passwordEncoder);
        service = new AuthService(users, encoder, accessTokens, refreshTokens);
        testUsers = new TestUsers(jdbc);
    }

    @Test
    void shouldComparePasswordOnceForUnknownEmail() {
        var failure = failedLogin("ninguem-" + System.nanoTime() + "@stockflow.local", "qualquer-senha-longa");

        assertThat(encoder.matchesCalls()).hasValue(1);
        assertThat(failure).isNotNull();
    }

    @Test
    void shouldComparePasswordOnceForInactiveUserWithCorrectPassword() {
        var user = testUsers.inactive();

        var failure = failedLogin(user.email(), user.password());

        assertThat(encoder.matchesCalls()).hasValue(1);
        assertThat(failure).isNotNull();
    }

    @Test
    void shouldComparePasswordOnceForWrongPassword() {
        var user = testUsers.operator();

        var failure = failedLogin(user.email(), "senha-errada-mas-longa");

        assertThat(encoder.matchesCalls()).hasValue(1);
        assertThat(failure).isNotNull();
    }

    @Test
    void shouldGiveTheSameFailureForEveryRejectedLogin() {
        var inactive = testUsers.inactive();
        var active = testUsers.operator();

        var unknown = failedLogin("ninguem-" + System.nanoTime() + "@stockflow.local", "qualquer-senha-longa");
        var inactiveFailure = failedLogin(inactive.email(), inactive.password());
        var wrongPassword = failedLogin(active.email(), "senha-errada-mas-longa");

        assertThat(inactiveFailure.getMessage()).isEqualTo(unknown.getMessage());
        assertThat(wrongPassword.getMessage()).isEqualTo(unknown.getMessage());
        assertThat(inactiveFailure.type()).isEqualTo(unknown.type());
        assertThat(wrongPassword.type()).isEqualTo(unknown.type());
    }

    @Test
    void shouldComparePasswordOnceAndStartSessionForValidCredentials() {
        var user = testUsers.operator();

        var session = service.login(user.email(), user.password());

        assertThat(encoder.matchesCalls()).hasValue(1);
        assertThat(session.accessToken()).isNotBlank();
        assertThat(session.refreshToken()).isNotBlank();
    }

    private InvalidCredentialsException failedLogin(String email, String password) {
        return catchThrowableOfType(InvalidCredentialsException.class, () -> service.login(email, password));
    }

    private static class CountingEncoder implements PasswordEncoder {

        private final PasswordEncoder delegate;
        private final AtomicInteger matchesCalls = new AtomicInteger();

        CountingEncoder(PasswordEncoder delegate) {
            this.delegate = delegate;
        }

        AtomicInteger matchesCalls() {
            return matchesCalls;
        }

        @Override
        public String encode(CharSequence rawPassword) {
            return delegate.encode(rawPassword);
        }

        @Override
        public boolean matches(CharSequence rawPassword, String encodedPassword) {
            matchesCalls.incrementAndGet();
            return delegate.matches(rawPassword, encodedPassword);
        }
    }
}
