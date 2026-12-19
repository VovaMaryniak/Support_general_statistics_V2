CREATE TABLE categories (
    id     BIGSERIAL PRIMARY KEY,
    name   VARCHAR(200) NOT NULL UNIQUE,
    active BOOLEAN      NOT NULL DEFAULT TRUE
);

CREATE TABLE interactions (
    id                BIGSERIAL PRIMARY KEY,
    source            VARCHAR(20)  NOT NULL,
    external_id       VARCHAR(200) NOT NULL,
    channel           VARCHAR(200) NOT NULL DEFAULT '',
    chat_id           VARCHAR(200) NOT NULL DEFAULT '',
    direction         VARCHAR(3)   NOT NULL DEFAULT 'IN',
    created_at        TIMESTAMPTZ  NOT NULL,
    customer_name     VARCHAR(300) NOT NULL DEFAULT '',
    customer_phone    VARCHAR(32)  NOT NULL DEFAULT '',
    customer_org      VARCHAR(300) NOT NULL DEFAULT '',
    customer_position VARCHAR(200) NOT NULL DEFAULT '',
    manager           VARCHAR(200) NOT NULL DEFAULT '',
    question          TEXT         NOT NULL DEFAULT '',
    category_id       BIGINT REFERENCES categories (id) ON DELETE SET NULL,
    comment           TEXT         NOT NULL DEFAULT '',
    status            VARCHAR(100) NOT NULL DEFAULT '',
    duration_sec      INTEGER,
    url               VARCHAR(500) NOT NULL DEFAULT '',
    raw_text          TEXT         NOT NULL DEFAULT '',
    synced_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uniq_interaction_source_external_id UNIQUE (source, external_id)
);
CREATE INDEX idx_interactions_created_at ON interactions (created_at);
CREATE INDEX idx_interactions_source_created ON interactions (source, created_at);
CREATE INDEX idx_interactions_phone ON interactions (customer_phone);
CREATE INDEX idx_interactions_manager ON interactions (manager);
CREATE INDEX idx_interactions_channel ON interactions (channel);

CREATE TABLE improvement_ideas (
    id             BIGSERIAL PRIMARY KEY,
    interaction_id BIGINT REFERENCES interactions (id) ON DELETE SET NULL,
    kind           VARCHAR(20)  NOT NULL DEFAULT '',
    summary        TEXT         NOT NULL DEFAULT '',
    product_area   VARCHAR(200) NOT NULL DEFAULT '',
    source_text    TEXT         NOT NULL DEFAULT '',
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE sync_log (
    id            BIGSERIAL PRIMARY KEY,
    source        VARCHAR(20) NOT NULL,
    started_at    TIMESTAMPTZ NOT NULL,
    finished_at   TIMESTAMPTZ,
    status        VARCHAR(10) NOT NULL,
    window_start  TIMESTAMPTZ,
    window_end    TIMESTAMPTZ,
    created_count INTEGER     NOT NULL DEFAULT 0,
    updated_count INTEGER     NOT NULL DEFAULT 0,
    error         TEXT        NOT NULL DEFAULT ''
);
CREATE INDEX idx_sync_log_source_started ON sync_log (source, started_at DESC);

CREATE TABLE app_users (
    id            BIGSERIAL PRIMARY KEY,
    username      VARCHAR(100) NOT NULL UNIQUE,
    full_name     VARCHAR(200) NOT NULL DEFAULT '',
    password_hash VARCHAR(200) NOT NULL,
    role          VARCHAR(10)  NOT NULL DEFAULT 'USER',
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_login_at TIMESTAMPTZ
);
