-- Інші імена менеджера (старі ПІБ, імена з Jira/Binotel/месенджерів), які відповідають користувачу програми.
-- Звернення з таким іменем записуються під поточним ім'ям користувача.
CREATE TABLE manager_aliases (
    id         BIGSERIAL PRIMARY KEY,
    alias      VARCHAR(200) NOT NULL,
    user_id    BIGINT       NOT NULL REFERENCES app_users (id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_manager_aliases_alias ON manager_aliases (lower(alias));
