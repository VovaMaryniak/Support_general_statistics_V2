-- Історія змін: хто, коли і що змінив у кожному модулі
CREATE TABLE audit_log (
    id           BIGSERIAL PRIMARY KEY,
    at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    user_id      BIGINT        REFERENCES app_users (id) ON DELETE SET NULL,
    user_name    VARCHAR(200)  NOT NULL DEFAULT '',
    module       VARCHAR(30)   NOT NULL,
    action       VARCHAR(20)   NOT NULL,
    entity_id    BIGINT,
    entity_label VARCHAR(300)  NOT NULL DEFAULT '',
    link         VARCHAR(300)  NOT NULL DEFAULT '',
    message      VARCHAR(1000) NOT NULL DEFAULT '',
    details      TEXT          NOT NULL DEFAULT '',
    ip           VARCHAR(64)   NOT NULL DEFAULT ''
);
CREATE INDEX audit_log_at_idx ON audit_log (at DESC);
CREATE INDEX audit_log_entity_idx ON audit_log (module, entity_id);
CREATE INDEX audit_log_user_idx ON audit_log (user_id);
