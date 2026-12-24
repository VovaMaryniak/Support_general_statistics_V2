-- Закладки та нагадування: особисті записи користувача (бачить лише власник)
CREATE TABLE notes (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT       NOT NULL REFERENCES app_users (id) ON DELETE CASCADE,
    title       VARCHAR(200) NOT NULL,
    body        VARCHAR(4000) NOT NULL DEFAULT '',
    url         VARCHAR(2000) NOT NULL DEFAULT '',
    color       VARCHAR(20)  NOT NULL DEFAULT 'DEFAULT',
    pinned      BOOLEAN      NOT NULL DEFAULT FALSE,
    remind_at   TIMESTAMPTZ,
    repeat_rule VARCHAR(20)  NOT NULL DEFAULT 'NONE',
    done        BOOLEAN      NOT NULL DEFAULT FALSE,
    done_at     TIMESTAMPTZ,
    notified_at TIMESTAMPTZ,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX notes_user_idx ON notes (user_id);
CREATE INDEX notes_due_idx ON notes (remind_at) WHERE NOT done AND remind_at IS NOT NULL;
