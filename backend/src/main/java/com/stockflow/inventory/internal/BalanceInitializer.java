package com.stockflow.inventory.internal;

import com.stockflow.catalog.ProductCreated;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

// síncrono de propósito: uma falha aqui desfaz o cadastro do produto (research R1)
@Component
class BalanceInitializer {

    private final JdbcClient jdbc;

    BalanceInitializer(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @EventListener
    void on(ProductCreated event) {
        jdbc.sql("INSERT INTO inventory_balances (product_id, quantity) VALUES (:productId, 0)")
                .param("productId", event.productId())
                .update();
    }
}
