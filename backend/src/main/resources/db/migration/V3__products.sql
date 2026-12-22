CREATE TABLE products (
    id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sku          varchar(64)    NOT NULL UNIQUE,
    name         varchar(150)   NOT NULL CHECK (length(trim(name)) > 0),
    unit         varchar(3)     NOT NULL CHECK (unit IN ('UN', 'CX', 'PCT', 'KG', 'L', 'M')),
    min_quantity numeric(14, 3) NOT NULL DEFAULT 0 CHECK (min_quantity >= 0),
    active       boolean        NOT NULL DEFAULT true,
    created_at   timestamptz    NOT NULL DEFAULT now(),
    updated_at   timestamptz    NOT NULL DEFAULT now(),
    version      bigint         NOT NULL DEFAULT 0,
    CONSTRAINT ck_products_sku CHECK (sku = upper(sku) AND sku ~ '^[A-Z0-9][A-Z0-9._-]*$')
);

CREATE INDEX ix_products_name_search ON products USING gin (immutable_unaccent(lower(name)) gin_trgm_ops);
