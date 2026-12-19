# Тестовий сервер на Render (безкоштовно)

Після налаштування колеги відкривають програму з будь-якого пристрою за адресою виду
`https://support-stats.onrender.com`.

**Як це працює:** після кожного пушу в гілку `claude/java-stage1` (або `main`) GitHub Actions проганяє тести,
збирає Docker-образ і публікує його як `ghcr.io/vovamaryniak/support_general_statistics_v2:latest`.
Render запускає цей готовий образ.

**Обмеження безкоштовного тарифу Render:**
- сервіс засинає після 15 хв без відвідувачів; перше відкриття після сну — близько 1 хв;
- безкоштовна база PostgreSQL видаляється через 30 днів (для тестування досить; потім або платний план, або свій сервер);
- 512 МБ пам'яті — програмі вистачає (≈330 МБ).

## Крок 1. Зробити Docker-образ доступним (один раз)

Після першої успішної збірки на GitHub з'явиться пакет. За замовчуванням він приватний — зробіть його публічним
(у ньому немає паролів і ключів):

1. GitHub → ваш профіль → **Packages** → `support_general_statistics_v2`.
2. **Package settings** → внизу **Change visibility** → **Public** → підтвердити.

## Крок 2. База даних

1. Зареєструйтесь на https://render.com (можна через GitHub).
2. **New +** → **Postgres**.
3. Name: `support-stats-db`, Region: **Frankfurt (EU Central)**, Plan: **Free** → **Create Database**.
4. Коли база створиться, скопіюйте **Internal Database URL** (починається з `postgresql://`).

## Крок 3. Веб-сервіс

1. **New +** → **Web Service** → **Existing Image**.
2. Image URL: `ghcr.io/vovamaryniak/support_general_statistics_v2:latest` → **Connect**.
3. Name: `support-stats` (стане частиною адреси), Region: **Frankfurt** (та сама, що й база), Instance Type: **Free**.
4. **Environment Variables** — додайте:

   | Key | Value |
   |---|---|
   | `DATABASE_URL` | Internal Database URL з кроку 2 |
   | `APP_ADMIN_USERNAME` | `admin` |
   | `APP_ADMIN_PASSWORD` | придумайте надійний пароль (від 8 символів) |
   | `APP_DEMO_DATA` | `true` (тестові дані; потім можна видалити кнопкою) |
   | `DB_POOL_SIZE` | `5` |
   | `TIME_ZONE` | `Europe/Kyiv` |

5. **Advanced** → Health Check Path: `/actuator/health`.
6. **Deploy Web Service**. Перший запуск — 2–3 хв. Адреса з'явиться вгорі сторінки сервісу.

Увійдіть як `admin` з паролем з `APP_ADMIN_PASSWORD` і на сторінці **Користувачі** додайте колег.

## Крок 4 (необов'язково). Автоматичне оновлення

Щоб після кожного пушу Render сам підтягував нову версію:

1. Render → сервіс → **Settings** → **Deploy Hook** → скопіювати URL.
2. GitHub → репозиторій → **Settings** → **Secrets and variables** → **Actions** → **New repository secret**:
   Name `RENDER_DEPLOY_HOOK`, Secret — скопійований URL.

Без цього кроку нову версію можна запустити вручну: Render → сервіс → **Manual Deploy** → **Deploy latest reference**.

## Якщо щось не так

- **Сторінка довго відкривається** — сервіс прокидається після сну, зачекайте ~1 хв.
- **Помилка при старті** — Render → сервіс → **Logs**. Найчастіше: неправильно скопійований `DATABASE_URL`
  або база в іншому регіоні (тоді використайте **External Database URL**).
- **Render не може завантажити образ** — перевірте, що пакет на GitHub публічний (крок 1).
