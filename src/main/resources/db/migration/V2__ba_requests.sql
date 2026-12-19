-- Запити від закладів на обговорення з бізнес-аналітиками
CREATE TABLE ba_requests (
    id               BIGSERIAL PRIMARY KEY,
    manager_id       BIGINT       NOT NULL REFERENCES app_users (id),
    establishment    VARCHAR(200) NOT NULL,
    contact_person   VARCHAR(200) NOT NULL DEFAULT '',
    text             TEXT         NOT NULL,
    status           VARCHAR(10)  NOT NULL DEFAULT 'NEW',
    decision_comment TEXT         NOT NULL DEFAULT '',
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    decided_at       TIMESTAMPTZ
);
CREATE INDEX idx_ba_requests_manager ON ba_requests (manager_id, created_at DESC);
CREATE INDEX idx_ba_requests_status ON ba_requests (status);
