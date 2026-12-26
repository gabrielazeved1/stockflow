CREATE TABLE audit_logs (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    entity_type varchar(10) NOT NULL CHECK (entity_type IN ('PRODUCT', 'CATEGORY', 'SUPPLIER', 'USER')),
    entity_id   bigint      NOT NULL,
    action      varchar(12) NOT NULL CHECK (action IN ('CREATED', 'UPDATED', 'ACTIVATED', 'DEACTIVATED')),
    actor_id    bigint      NOT NULL REFERENCES users (id),
    changes     jsonb       NOT NULL CHECK (jsonb_typeof(changes) = 'object'),
    -- clock_timestamp ordena eventos da mesma transação, now() daria o mesmo instante a todos
    occurred_at timestamptz NOT NULL DEFAULT clock_timestamp()
);

CREATE INDEX ix_audit_entity ON audit_logs (entity_type, entity_id, occurred_at DESC, id DESC);
CREATE INDEX ix_audit_actor ON audit_logs (actor_id, occurred_at DESC, id DESC);
CREATE INDEX ix_audit_history ON audit_logs (occurred_at DESC, id DESC);

CREATE TRIGGER audit_logs_immutable_rows
    BEFORE UPDATE OR DELETE ON audit_logs
    FOR EACH ROW EXECUTE FUNCTION prevent_modification();

CREATE TRIGGER audit_logs_immutable_truncate
    BEFORE TRUNCATE ON audit_logs
    FOR EACH STATEMENT EXECUTE FUNCTION prevent_modification();
