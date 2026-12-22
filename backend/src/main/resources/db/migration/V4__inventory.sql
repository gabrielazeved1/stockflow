CREATE TABLE inventory_balances (
    product_id bigint         PRIMARY KEY REFERENCES products (id),
    quantity   numeric(14, 3) NOT NULL DEFAULT 0 CHECK (quantity >= 0),
    updated_at timestamptz    NOT NULL DEFAULT now()
);

CREATE TABLE stock_movements (
    id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    product_id       bigint         NOT NULL REFERENCES products (id),
    type             varchar(10)    NOT NULL CHECK (type IN ('INBOUND', 'OUTBOUND', 'ADJUSTMENT')),
    reason           varchar(20)    NOT NULL,
    quantity_delta   numeric(14, 3) NOT NULL CHECK (quantity_delta <> 0),
    balance_before   numeric(14, 3) NOT NULL CHECK (balance_before >= 0),
    balance_after    numeric(14, 3) NOT NULL CHECK (balance_after >= 0),
    counted_quantity numeric(14, 3),
    unit_cost        numeric(19, 4) CHECK (unit_cost >= 0),
    notes            varchar(500),
    idempotency_key  varchar(64)    NOT NULL,
    request_hash     char(64)       NOT NULL,
    created_by       bigint         NOT NULL REFERENCES users (id),
    occurred_at      timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT ck_movements_reason CHECK (
        (type = 'INBOUND' AND reason IN ('PURCHASE', 'CUSTOMER_RETURN'))
        OR (type = 'OUTBOUND' AND reason IN ('SALE', 'LOSS', 'DAMAGE', 'INTERNAL_USE', 'RETURN_TO_SUPPLIER'))
        OR (type = 'ADJUSTMENT' AND reason = 'INVENTORY_COUNT')),
    CONSTRAINT ck_movements_direction CHECK (
        (type = 'INBOUND' AND quantity_delta > 0)
        OR (type = 'OUTBOUND' AND quantity_delta < 0)
        OR type = 'ADJUSTMENT'),
    CONSTRAINT ck_movements_balance CHECK (balance_after = balance_before + quantity_delta),
    -- is not null explícito porque um check que resulta em null é aceito
    CONSTRAINT ck_movements_counted CHECK (
        (type = 'ADJUSTMENT' AND counted_quantity IS NOT NULL AND counted_quantity = balance_after)
        OR (type <> 'ADJUSTMENT' AND counted_quantity IS NULL)),
    CONSTRAINT ck_movements_notes CHECK (
        type <> 'ADJUSTMENT' OR (notes IS NOT NULL AND length(trim(notes)) >= 10)),
    CONSTRAINT ck_movements_unit_cost CHECK ((reason = 'PURCHASE') = (unit_cost IS NOT NULL)),
    CONSTRAINT uq_movements_idempotency UNIQUE (created_by, idempotency_key)
);

CREATE INDEX ix_movements_product_history ON stock_movements (product_id, occurred_at DESC, id DESC);
CREATE INDEX ix_movements_history ON stock_movements (occurred_at DESC, id DESC);

CREATE TRIGGER stock_movements_immutable_rows
    BEFORE UPDATE OR DELETE ON stock_movements
    FOR EACH ROW EXECUTE FUNCTION prevent_modification();

CREATE TRIGGER stock_movements_immutable_truncate
    BEFORE TRUNCATE ON stock_movements
    FOR EACH STATEMENT EXECUTE FUNCTION prevent_modification();
