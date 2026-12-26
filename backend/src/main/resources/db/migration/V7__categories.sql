CREATE TABLE categories (
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name       varchar(120) NOT NULL CHECK (length(trim(name)) > 0),
    parent_id  bigint       REFERENCES categories (id),
    active     boolean      NOT NULL DEFAULT true,
    created_at timestamptz  NOT NULL DEFAULT now(),
    updated_at timestamptz  NOT NULL DEFAULT now(),
    version    bigint       NOT NULL DEFAULT 0,
    CONSTRAINT ck_categories_parent CHECK (parent_id IS NULL OR parent_id <> id)
);

-- coalesce porque null nunca é igual a null em um índice único e duas raízes de mesmo nome passariam
CREATE UNIQUE INDEX uq_categories_parent_name
    ON categories (COALESCE(parent_id, 0), immutable_unaccent(lower(name)));

CREATE INDEX ix_categories_parent ON categories (parent_id);
