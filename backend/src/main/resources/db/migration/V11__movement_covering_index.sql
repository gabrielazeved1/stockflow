-- o painel agrega o período só com estas colunas, então a consulta é atendida sem ler a tabela
CREATE INDEX ix_movements_period_covering
    ON stock_movements (occurred_at) INCLUDE (product_id, type, reason, quantity_delta);
