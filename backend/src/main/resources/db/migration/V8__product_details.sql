ALTER TABLE products
    ADD COLUMN description varchar(1000),
    ADD COLUMN category_id bigint REFERENCES categories (id),
    ADD COLUMN cost_price  numeric(19, 4) CONSTRAINT ck_products_cost_price CHECK (cost_price >= 0),
    ADD COLUMN sale_price  numeric(19, 4) CONSTRAINT ck_products_sale_price CHECK (sale_price >= 0);

CREATE INDEX ix_products_category ON products (category_id);
