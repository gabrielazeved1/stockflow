CREATE TABLE suppliers (
    id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    legal_name   varchar(150) NOT NULL CHECK (length(trim(legal_name)) > 0),
    contact_name varchar(120),
    cnpj         char(14) CONSTRAINT uq_suppliers_cnpj UNIQUE CHECK (cnpj ~ '^[0-9]{14}$'),
    email        varchar(254),
    phone        varchar(30),
    street       varchar(150),
    number       varchar(20),
    complement   varchar(100),
    district     varchar(100),
    city         varchar(100),
    state        char(2) CHECK (state IN ('AC', 'AL', 'AP', 'AM', 'BA', 'CE', 'DF', 'ES', 'GO', 'MA', 'MT', 'MS', 'MG',
                                          'PA', 'PB', 'PR', 'PE', 'PI', 'RJ', 'RN', 'RS', 'RO', 'RR', 'SC', 'SP',
                                          'SE', 'TO')),
    zip_code     char(8) CHECK (zip_code ~ '^[0-9]{8}$'),
    active       boolean      NOT NULL DEFAULT true,
    created_at   timestamptz  NOT NULL DEFAULT now(),
    updated_at   timestamptz  NOT NULL DEFAULT now(),
    version      bigint       NOT NULL DEFAULT 0
);

CREATE INDEX ix_suppliers_name_search ON suppliers USING gin (immutable_unaccent(lower(legal_name)) gin_trgm_ops);
