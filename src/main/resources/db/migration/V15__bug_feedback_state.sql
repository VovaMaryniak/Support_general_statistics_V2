-- Баги та фідбек: проміжні стани — «Не додзвонились» (зі спробами) і «Очікуємо фідбек»
ALTER TABLE bug_clients ADD COLUMN feedback_state VARCHAR(20) NOT NULL DEFAULT 'NONE';
ALTER TABLE bug_clients ADD COLUMN attempts INT NOT NULL DEFAULT 0;
ALTER TABLE bug_clients ADD COLUMN last_attempt_at TIMESTAMPTZ;
ALTER TABLE bug_clients ADD COLUMN last_attempt_by_id BIGINT REFERENCES app_users (id) ON DELETE SET NULL;
ALTER TABLE bug_clients ADD COLUMN last_attempt_by VARCHAR(200) NOT NULL DEFAULT '';
ALTER TABLE bug_clients ADD COLUMN state_note VARCHAR(500) NOT NULL DEFAULT '';
UPDATE bug_clients SET feedback_state = 'DONE' WHERE notified;
