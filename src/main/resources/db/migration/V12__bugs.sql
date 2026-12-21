-- Баги та фідбек клієнтам: які клієнти зверталися з багом, щоб після виправлення
-- повідомити їх і позначити, кому фідбек уже надано.
CREATE TABLE bugs (
    id            BIGSERIAL PRIMARY KEY,
    title         VARCHAR(300)  NOT NULL,
    description   VARCHAR(4000) NOT NULL DEFAULT '',
    tracker_url   VARCHAR(2000) NOT NULL DEFAULT '',
    status        VARCHAR(20)   NOT NULL DEFAULT 'OPEN',
    fix_note      VARCHAR(2000) NOT NULL DEFAULT '',
    fixed_at      TIMESTAMPTZ,
    created_by_id BIGINT REFERENCES app_users (id) ON DELETE SET NULL,
    created_by    VARCHAR(200)  NOT NULL DEFAULT '',
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    demo          BOOLEAN       NOT NULL DEFAULT FALSE
);
CREATE INDEX idx_bugs_status ON bugs (status);

CREATE TABLE bug_clients (
    id                BIGSERIAL PRIMARY KEY,
    bug_id            BIGINT       NOT NULL REFERENCES bugs (id) ON DELETE CASCADE,
    interaction_id    BIGINT REFERENCES interactions (id) ON DELETE SET NULL,
    customer_org      VARCHAR(300) NOT NULL DEFAULT '',
    customer_name     VARCHAR(200) NOT NULL DEFAULT '',
    customer_position VARCHAR(200) NOT NULL DEFAULT '',
    phone             VARCHAR(40)  NOT NULL DEFAULT '',
    contact           VARCHAR(300) NOT NULL DEFAULT '',
    channel           VARCHAR(60)  NOT NULL DEFAULT '',
    reported_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    note              VARCHAR(1000) NOT NULL DEFAULT '',
    added_by_id       BIGINT REFERENCES app_users (id) ON DELETE SET NULL,
    added_by          VARCHAR(200) NOT NULL DEFAULT '',
    added_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    notified          BOOLEAN      NOT NULL DEFAULT FALSE,
    notified_at       TIMESTAMPTZ,
    notified_by_id    BIGINT REFERENCES app_users (id) ON DELETE SET NULL,
    notified_by       VARCHAR(200) NOT NULL DEFAULT '',
    notified_via      VARCHAR(60)  NOT NULL DEFAULT ''
);
CREATE INDEX idx_bug_clients_bug ON bug_clients (bug_id);
CREATE INDEX idx_bug_clients_interaction ON bug_clients (interaction_id);
CREATE UNIQUE INDEX uq_bug_clients_interaction ON bug_clients (bug_id, interaction_id) WHERE interaction_id IS NOT NULL;
