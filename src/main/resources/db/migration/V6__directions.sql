-- Відповідальні менеджери за напрямки звернень (Outlook, Jira Service Management)
CREATE TABLE direction_members (
    id         BIGSERIAL PRIMARY KEY,
    source     VARCHAR(20)  NOT NULL,
    user_id    BIGINT       NOT NULL REFERENCES app_users (id) ON DELETE CASCADE,
    position   INTEGER      NOT NULL DEFAULT 0,
    created_by VARCHAR(200) NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uniq_direction_member UNIQUE (source, user_id)
);
CREATE INDEX idx_direction_members_source ON direction_members (source, position);
