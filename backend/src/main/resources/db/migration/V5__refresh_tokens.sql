CREATE TABLE refresh_tokens (
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id    bigint      NOT NULL REFERENCES users (id),
    token_hash char(64)    NOT NULL,
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz,
    CONSTRAINT uq_refresh_tokens_hash UNIQUE (token_hash)
);

-- a revogação em massa só olha as credenciais ainda ativas do usuário
CREATE INDEX ix_refresh_tokens_active_by_user ON refresh_tokens (user_id) WHERE revoked_at IS NULL;
