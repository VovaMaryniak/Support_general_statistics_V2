# Support_general_statistics_V2

Єдина статистика звернень техпідтримки: збирає звернення з усіх каналів в одну базу,
рахує їх за день, місяць і довільний період та показує у зручному веб-інтерфейсі.

**Стек:** Java 21 · Spring Boot 4 · PostgreSQL · Flyway · Thymeleaf · Apache POI · Docker.

## Що вміє (етап 1)

- **Огляд:** кількість звернень за будь-який період і порівняння з попереднім, середня кількість на день,
  пропущені дзвінки, дзвінки без картки, графік по днях, розбивка за джерелом, каналом і чатом,
  менеджером, категорією, по місяцях. Швидкі кнопки періодів («Сьогодні», «7 днів», «Минулий місяць»…).
  Кожен показник клікабельний і відкриває відфільтрований список.
- **Звернення:** список із пошуком (клієнт, телефон, питання, ID), фільтрами і вкладками
  «Усі / Враховані / Пропущені / Без картки».
- **Картка дзвінка:** менеджер заповнює лише питання, категорію і коментар. ПІБ, посада і заклад
  підставляються автоматично за номером телефону. Кнопка «Зберегти і до наступного без картки».
- **Імпорт Excel** чинного журналу дзвінків прямо з браузера (перетягнути файл), без дублів при повторі.
- **Експорт в Excel** будь-якої вибірки: підсумок, по днях, повний список.
- **Jira Service Management** (Cloud і Data Center) та **Binotel**: автоматична інкрементальна синхронізація
  з повторами при збоях і журналом запусків; ручний запуск кнопкою.
- **Користувачі та ролі:** «Користувач» (перегляд, заповнення карток, імпорт) і «Адміністратор»
  (ще й користувачі та синхронізація). Кожен може змінити свій пароль.

## Швидкий старт для тестування

Потрібен лише Docker (Docker Desktop на Windows/macOS або Docker Engine на Linux).

```bash
git clone -b claude/java-stage1 https://github.com/VovaMaryniak/Support_general_statistics_V2.git
cd Support_general_statistics_V2
cp .env.example .env          # за бажанням змініть паролі
docker compose up -d --build  # перший запуск збирає застосунок ~3–5 хв
```

Відкрийте **http://localhost:8080** і увійдіть: логін `admin`, пароль — значення `APP_ADMIN_PASSWORD` з `.env`
(у прикладі `change-me-please`).

З `APP_DEMO_DATA=true` система одразу заповнюється вигаданими зверненнями за 60 днів, щоб було що подивитися.
Видалити їх: **Синхронізація → Видалити тестові дані**.

Зупинити: `docker compose down` (дані зберігаються). Повністю очистити базу: `docker compose down -v`.

## Тестовий сервер в інтернеті (Render)

Щоб колеги могли тестувати з телефонів і різних комп'ютерів — покрокова інструкція: [docs/RENDER.md](docs/RENDER.md).

## Розгортання на сервері

1. Сервер з Docker (рекомендовано 2–4 vCPU, 4–8 ГБ RAM, Ubuntu 24.04).
2. Клонувати репозиторій, створити `.env` з `.env.example`:
   - **обов'язково** змінити `APP_ADMIN_PASSWORD` і `POSTGRES_PASSWORD`;
   - `APP_DEMO_DATA=false`.
3. `docker compose up -d --build`.
4. Поставити перед застосунком nginx або Caddy з HTTPS (наприклад, `stats.компанія.ua` → `localhost:8080`).
5. Увійти як `admin`, на сторінці **Користувачі** додати колег.

Оновлення: `git pull && docker compose up -d --build`. Міграції бази застосовуються автоматично.

### Бекап бази

```bash
docker compose exec -T db sh -c 'pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB"' | gzip > backup_$(date +%F).sql.gz
```

## Підключення джерел

Задайте змінні в `.env` і перезапустіть: `docker compose up -d`. Ключі зберігаються лише в `.env`.

**Jira Service Management**
- Cloud: `JIRA_ENABLED=true`, `JIRA_DEPLOYMENT=cloud`, `JIRA_BASE_URL=https://<компанія>.atlassian.net`,
  `JIRA_EMAIL`, `JIRA_API_TOKEN` (id.atlassian.com → Security → API tokens). Досить права перегляду проєкту.
- Data Center: `JIRA_DEPLOYMENT=datacenter`, `JIRA_API_TOKEN` — Personal Access Token.
- `JIRA_PROJECTS` — ключі проєктів через кому.

**Binotel:** `BINOTEL_ENABLED=true`, `BINOTEL_KEY`, `BINOTEL_SECRET`. Беруться вхідні дзвінки:
прийняті рахуються як звернення, пропущені показуються окремо.

Стан і журнал синхронізації — на сторінці **Синхронізація** (для адміністраторів).

## Правила підрахунку

- Одне звернення = один тікет Jira / один дзвінок / один рядок Excel.
- Дзвінки: рахуються вхідні прийняті; пропущені — окремою метрикою; вихідні не рахуються.
- Унікальність за `(source, external_id)`: повторна синхронізація чи імпорт не створюють дублів.
- Поля, які заповнює людина (питання, категорія, коментар), синхронізація не перезаписує.

## Розробка

```bash
docker run -d --name pg -e POSTGRES_DB=support_stats -e POSTGRES_USER=support_stats \
  -e POSTGRES_PASSWORD=support_stats -p 5432:5432 postgres:17-alpine
APP_ADMIN_PASSWORD=admin12345 APP_DEMO_DATA=true mvn spring-boot:run
mvn verify    # тести (потрібен Docker: Testcontainers піднімає PostgreSQL)
```

Структура: `domain` — сутності, `repo` — доступ до БД, `service` — логіка (статистика, імпорт, експорт),
`integration` — Jira, Binotel і планувальник, `web` — контролери, `resources/templates` — сторінки,
`resources/db/migration` — міграції Flyway.

## Далі

Outlook → Telegram → Viber і форма ручної фіксації → аналіз побажань і щотижневий дайджест → розширена адмінка.
