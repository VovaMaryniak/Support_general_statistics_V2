-- Запити до БА: дата звернення, телефон ініціатора, менеджер, який отримав запит від клієнта
ALTER TABLE ba_requests ADD COLUMN request_date DATE;
ALTER TABLE ba_requests ADD COLUMN initiator_phone VARCHAR(40) NOT NULL DEFAULT '';
ALTER TABLE ba_requests ADD COLUMN receiver_id BIGINT REFERENCES app_users (id) ON DELETE SET NULL;
ALTER TABLE ba_requests ADD COLUMN receiver_name VARCHAR(200) NOT NULL DEFAULT '';
UPDATE ba_requests SET request_date = (created_at AT TIME ZONE 'Europe/Kyiv')::date,
                       receiver_id = manager_id, receiver_name = manager_name;
ALTER TABLE ba_requests ALTER COLUMN request_date SET NOT NULL;
ALTER TABLE ba_requests ALTER COLUMN request_date SET DEFAULT CURRENT_DATE;
CREATE INDEX idx_ba_requests_receiver ON ba_requests (receiver_id);
