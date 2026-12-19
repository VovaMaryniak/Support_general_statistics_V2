-- Відсутність менеджерів: вихідні, відпустки, відсутність у певний час
CREATE TABLE absences (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT       NOT NULL REFERENCES app_users (id) ON DELETE CASCADE,
    type       VARCHAR(10)  NOT NULL,
    start_at   TIMESTAMPTZ  NOT NULL,
    end_at     TIMESTAMPTZ  NOT NULL,
    comment    VARCHAR(500) NOT NULL DEFAULT '',
    created_by VARCHAR(200) NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT absences_period CHECK (end_at > start_at)
);
CREATE INDEX idx_absences_user_period ON absences (user_id, start_at, end_at);
CREATE INDEX idx_absences_period ON absences (start_at, end_at);
