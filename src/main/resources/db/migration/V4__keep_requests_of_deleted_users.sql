-- Запити до БА зберігаються після видалення користувача: ім'я автора запам'ятовуємо окремо
ALTER TABLE ba_requests ADD COLUMN manager_name VARCHAR(200) NOT NULL DEFAULT '';
UPDATE ba_requests r SET manager_name = CASE WHEN u.full_name <> '' THEN u.full_name ELSE u.username END
FROM app_users u WHERE u.id = r.manager_id;
ALTER TABLE ba_requests ALTER COLUMN manager_id DROP NOT NULL;
ALTER TABLE ba_requests DROP CONSTRAINT ba_requests_manager_id_fkey;
ALTER TABLE ba_requests ADD CONSTRAINT ba_requests_manager_id_fkey
    FOREIGN KEY (manager_id) REFERENCES app_users (id) ON DELETE SET NULL;
