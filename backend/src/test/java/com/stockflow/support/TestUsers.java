package com.stockflow.support;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

public class TestUsers {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder(4);

    private final JdbcClient jdbc;

    public TestUsers(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record TestUser(long id, String email, String password) {
    }

    public TestUser admin() {
        return create("ADMIN", true);
    }

    public TestUser manager() {
        return create("MANAGER", true);
    }

    public TestUser operator() {
        return create("OPERATOR", true);
    }

    public TestUser inactive() {
        return create("OPERATOR", false);
    }

    private TestUser create(String role, boolean active) {
        var email = role.toLowerCase() + "-" + UUID.randomUUID() + "@stockflow.local";
        var password = "senha-" + UUID.randomUUID();
        var id = jdbc.sql("""
                INSERT INTO users (name, email, password_hash, role, active)
                VALUES (:name, :email, :hash, :role, :active)
                RETURNING id
                """)
                .param("name", "Usuário " + role)
                .param("email", email)
                .param("hash", "{bcrypt}" + ENCODER.encode(password))
                .param("role", role)
                .param("active", active)
                .query(Long.class)
                .single();
        return new TestUser(id, email, password);
    }
}
