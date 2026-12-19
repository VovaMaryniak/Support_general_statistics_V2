-- Люди прив'язуються до облікового запису (id), а не до тексту імені: ПІБ завжди актуальне,
-- і в системі можуть бути двоє людей з однаковим ім'ям. Текстові колонки лишаються як знімок
-- (ім'я з джерела або ім'я на момент видалення користувача).

CREATE FUNCTION pg_temp.display_name(u app_users) RETURNS text AS
$$ SELECT CASE WHEN u.full_name <> '' THEN u.full_name ELSE u.username END $$ LANGUAGE sql;

-- Звернення: хто веде
ALTER TABLE interactions ADD COLUMN manager_id BIGINT REFERENCES app_users (id) ON DELETE SET NULL;
CREATE INDEX idx_interactions_manager_id ON interactions (manager_id);

-- спершу явні прив'язки імен, потім — лише однозначний збіг (рівно один користувач з таким ім'ям)
UPDATE interactions i SET manager_id = a.user_id
FROM manager_aliases a
WHERE i.manager_id IS NULL AND i.manager <> '' AND lower(i.manager) = lower(a.alias);

UPDATE interactions i SET manager_id = u.id
FROM app_users u
WHERE i.manager_id IS NULL AND i.manager <> '' AND lower(i.manager) = lower(pg_temp.display_name(u))
  AND (SELECT count(*) FROM app_users v WHERE lower(pg_temp.display_name(v)) = lower(i.manager)) = 1;

-- Хто вніс запис
ALTER TABLE workoffs ADD COLUMN created_by_id BIGINT REFERENCES app_users (id) ON DELETE SET NULL;
ALTER TABLE absences ADD COLUMN created_by_id BIGINT REFERENCES app_users (id) ON DELETE SET NULL;
ALTER TABLE direction_members ADD COLUMN created_by_id BIGINT REFERENCES app_users (id) ON DELETE SET NULL;

UPDATE workoffs t SET created_by_id = u.id FROM app_users u
WHERE t.created_by <> '' AND lower(t.created_by) = lower(pg_temp.display_name(u))
  AND (SELECT count(*) FROM app_users v WHERE lower(pg_temp.display_name(v)) = lower(t.created_by)) = 1;
UPDATE absences t SET created_by_id = u.id FROM app_users u
WHERE t.created_by <> '' AND lower(t.created_by) = lower(pg_temp.display_name(u))
  AND (SELECT count(*) FROM app_users v WHERE lower(pg_temp.display_name(v)) = lower(t.created_by)) = 1;
UPDATE direction_members t SET created_by_id = u.id FROM app_users u
WHERE t.created_by <> '' AND lower(t.created_by) = lower(pg_temp.display_name(u))
  AND (SELECT count(*) FROM app_users v WHERE lower(pg_temp.display_name(v)) = lower(t.created_by)) = 1;
