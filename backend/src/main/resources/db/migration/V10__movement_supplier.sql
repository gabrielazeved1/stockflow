ALTER TABLE stock_movements
    ADD COLUMN supplier_id bigint REFERENCES suppliers (id),
    ADD CONSTRAINT ck_movements_supplier_reason
        CHECK (supplier_id IS NULL OR reason IN ('PURCHASE', 'RETURN_TO_SUPPLIER'));

-- not valid porque as movimentações antigas são imutáveis e não têm fornecedor, a regra vale só para as novas
ALTER TABLE stock_movements
    ADD CONSTRAINT ck_movements_supplier_required
        CHECK ((reason IN ('PURCHASE', 'RETURN_TO_SUPPLIER')) = (supplier_id IS NOT NULL)) NOT VALID;

CREATE INDEX ix_movements_supplier ON stock_movements (supplier_id) WHERE supplier_id IS NOT NULL;
