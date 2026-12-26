package com.stockflow.support;

import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

public class TestCategories {

    private final RestClient client;
    private final JdbcClient jdbc;

    // o client precisa autenticar como ADMIN ou MANAGER
    public TestCategories(RestClient client, JdbcClient jdbc) {
        this.client = client;
        this.jdbc = jdbc;
    }

    public long createRoot() {
        return create(null);
    }

    public long createChild(long parentId) {
        return create(parentId);
    }

    // desativa direto no banco para testes que precisam de categoria inativa sem passar pelas regras
    public void deactivate(long id) {
        jdbc.sql("UPDATE categories SET active = false WHERE id = :id").param("id", id).update();
    }

    private long create(Long parentId) {
        var name = "Categoria " + UUID.randomUUID().toString().substring(0, 8);
        var body = parentId == null
                ? "{\"name\": \"%s\"}".formatted(name)
                : "{\"name\": \"%s\", \"parentId\": %d}".formatted(name, parentId);
        client.post().uri("/api/v1/categories")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity();
        return jdbc.sql("SELECT id FROM categories WHERE name = :name").param("name", name).query(Long.class).single();
    }
}
