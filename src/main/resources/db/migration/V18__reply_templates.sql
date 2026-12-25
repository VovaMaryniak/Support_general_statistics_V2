-- Шаблони відповідей на чати: спільні для всього відділу
CREATE TABLE reply_templates (
    id            BIGSERIAL PRIMARY KEY,
    title         VARCHAR(200)  NOT NULL,
    group_name    VARCHAR(100)  NOT NULL DEFAULT '',
    body          VARCHAR(4000) NOT NULL,
    pinned        BOOLEAN       NOT NULL DEFAULT FALSE,
    uses          INTEGER       NOT NULL DEFAULT 0,
    last_used_at  TIMESTAMPTZ,
    created_by_id BIGINT        REFERENCES app_users (id) ON DELETE SET NULL,
    created_by    VARCHAR(200)  NOT NULL DEFAULT '',
    updated_by    VARCHAR(200)  NOT NULL DEFAULT '',
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX reply_templates_group_idx ON reply_templates (group_name);

-- Стартовий набір, щоб сторінка не була порожньою; можна змінити або видалити
INSERT INTO reply_templates (title, group_name, body, pinned) VALUES
('Привітання', 'Початок розмови',
 'Добрий день, {Ім’я}! Технічна підтримка МІС на зв’язку. Чим можемо допомогти?', TRUE),
('Потрібно уточнити деталі', 'Уточнення',
 'Щоб ми швидше розібралися, надішліть, будь ласка:' || chr(10) || '— назву закладу та ПІБ користувача;' || chr(10) ||
 '— що саме ви робили і на якому кроці виникла помилка;' || chr(10) || '— скриншот повідомлення про помилку.', TRUE),
('Взяли в роботу', 'Уточнення',
 'Дякуємо, {Ім’я}! Ми передали ваше звернення фахівцям. Щойно буде результат — повідомимо вам.', FALSE),
('Очікуйте, перевіряємо', 'Уточнення',
 'Перевіряємо інформацію, будь ласка, зачекайте кілька хвилин.', FALSE),
('Проблему виправлено', 'Вирішення',
 'Добрий день, {Ім’я}! Проблему «{Проблема}» виправлено. Перевірте, будь ласка, чи все працює. Якщо помилка повториться — напишіть нам.', FALSE),
('Посилання на інструкцію', 'Вирішення',
 'Покрокова інструкція, як це зробити: {Посилання}' || chr(10) || 'Якщо щось не вийде — пишіть, допоможемо.', FALSE),
('Питання до ЕСОЗ', 'Вирішення',
 'Ця помилка виникає на боці ЕСОЗ (центральної бази). Ми передали інформацію, щойно отримаємо відповідь — повідомимо вам.', FALSE),
('Завершення розмови', 'Завершення',
 'Раді були допомогти! Якщо виникнуть ще питання — звертайтеся. Гарного дня!', FALSE);
