package com.stockflow.support;

import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

public class TestProducts {

    private final RestClient client;
    private final JdbcClient jdbc;

    // o client precisa autenticar como ADMIN ou MANAGER
    public TestProducts(RestClient client, JdbcClient jdbc) {
        this.client = client;
        this.jdbc = jdbc;
    }

    public long create(String unit) {
        var sku = "TST-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        client.post().uri("/api/v1/products")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"sku\": \"%s\", \"name\": \"Produto de teste\", \"unit\": \"%s\"}".formatted(sku, unit))
                .retrieve()
                .toBodilessEntity();
        return jdbc.sql("SELECT id FROM products WHERE sku = :sku").param("sku", sku).query(Long.class).single();
    }
}
