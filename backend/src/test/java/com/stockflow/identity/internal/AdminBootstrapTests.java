package com.stockflow.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.stockflow.TestcontainersConfiguration;
import com.stockflow.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class AdminBootstrapTests {

    private static final String EMAIL = "admin-inicial@stockflow.local";
    private static final String PASSWORD = "senha-inicial-forte";

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private AuthService authService;

    @BeforeEach
    void withoutAdmins() {
        // o banco é compartilhado entre os testes, o rollback desfaz o rebaixamento
        jdbc.sql("UPDATE users SET role = 'MANAGER' WHERE role = 'ADMIN'").update();
    }

    @Test
    void shouldCreateAdminWhenNoneExists() throws Exception {
        bootstrap(EMAIL, PASSWORD).run(null);

        var hash = jdbc.sql("SELECT password_hash FROM users WHERE email = :email AND role = 'ADMIN' AND active")
                .param("email", EMAIL)
                .query(String.class)
                .single();
        assertThat(hash).startsWith("{bcrypt}");
        assertThat(passwordEncoder.matches(PASSWORD, hash)).isTrue();
    }

    @Test
    void shouldLetBootstrappedAdminLogIn() throws Exception {
        bootstrap(EMAIL, PASSWORD).run(null);

        var session = authService.login(EMAIL, PASSWORD);

        assertThat(session.accessToken()).isNotBlank();
        assertThat(session.refreshToken()).isNotBlank();
    }

    @Test
    void shouldNotCreateAdminWhenOneAlreadyExists() throws Exception {
        new TestUsers(jdbc).admin();

        bootstrap(EMAIL, PASSWORD).run(null);

        assertThat(countAdmins()).isEqualTo(1);
        assertThat(users.findByEmailIgnoreCase(EMAIL)).isEmpty();
    }

    @Test
    void shouldSkipWithoutFailingWhenVariablesAreMissing() {
        assertThatCode(() -> bootstrap("", "").run(null)).doesNotThrowAnyException();

        assertThat(countAdmins()).isZero();
    }

    private AdminBootstrap bootstrap(String email, String password) {
        return new AdminBootstrap(users, passwordEncoder, email, password);
    }

    private long countAdmins() {
        return jdbc.sql("SELECT count(*) FROM users WHERE role = 'ADMIN'").query(Long.class).single();
    }
}
