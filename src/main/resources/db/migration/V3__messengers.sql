-- Месенджери та пошта: одна розмова = одне звернення
ALTER TABLE interactions ADD COLUMN thread_key VARCHAR(255) NOT NULL DEFAULT '';
ALTER TABLE interactions ADD COLUMN last_message_at TIMESTAMPTZ;
CREATE INDEX idx_interactions_thread ON interactions (source, thread_key, created_at DESC) WHERE thread_key <> '';

-- Службовий стан інтеграцій (offset Telegram, час останнього вебхука тощо)
CREATE TABLE integration_state (
    name       VARCHAR(100) PRIMARY KEY,
    value      TEXT         NOT NULL DEFAULT '',
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
