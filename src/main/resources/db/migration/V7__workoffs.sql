-- Відпрацювання: години, які менеджер має відпрацювати (OWED), і зафіксовані відпрацювання (WORKED)
CREATE TABLE workoffs (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT       NOT NULL REFERENCES app_users (id) ON DELETE CASCADE,
    kind       VARCHAR(10)  NOT NULL,
    work_date  DATE         NOT NULL,
    minutes    INT          NOT NULL,
    comment    VARCHAR(500) NOT NULL DEFAULT '',
    created_by VARCHAR(200) NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT workoffs_minutes CHECK (minutes > 0)
);
CREATE INDEX idx_workoffs_user_date ON workoffs (user_id, work_date);
