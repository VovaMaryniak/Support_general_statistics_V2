-- Інструкції для користувачів МІС: посилання, відповідальний, дата редагування,
-- до яких технічних вимог ЕСОЗ інструкцію оновлено.
CREATE TABLE instructions (
    id               BIGSERIAL PRIMARY KEY,
    title            VARCHAR(300)  NOT NULL,
    url              VARCHAR(2000) NOT NULL,
    responsible_id   BIGINT REFERENCES app_users (id) ON DELETE SET NULL,
    responsible_name VARCHAR(200)  NOT NULL DEFAULT '',
    edited_on        DATE          NOT NULL,
    esoz_requirements VARCHAR(2000) NOT NULL DEFAULT '',
    created_by_id    BIGINT REFERENCES app_users (id) ON DELETE SET NULL,
    created_by       VARCHAR(200)  NOT NULL DEFAULT '',
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_instructions_edited_on ON instructions (edited_on DESC);
CREATE INDEX idx_instructions_responsible ON instructions (responsible_id);
