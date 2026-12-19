# Підключення Outlook, Telegram, Viber і WhatsApp

Кожне джерело вмикається змінними середовища: на Render це **Environment** сервісу, на власному сервері — файл `.env`.
Після зміни змінних застосунок треба перезапустити (Render робить це сам після **Save Changes**).
Стан кожного джерела видно на сторінці **Синхронізація** (для керівника відділу технічної підтримки).

Ключі й токени — лише в змінних середовища, ніколи не в коді й не в чатах.

Як рахуються звернення з месенджерів і пошти:
- **одна розмова = одне звернення**. Нове звернення в тому самому чаті відкривається, якщо клієнт написав
  після паузи понад `CHAT_NEW_INTERACTION_GAP_HOURS` (12 год за замовчуванням);
- **пошта**: один ланцюжок листів (тема з відповідями) = одне звернення;
- повідомлення **співробітників** нових звернень не створюють — вони лише підставляють менеджера в розмову.

---

## Outlook (Microsoft 365)

Програма раз на 10 хв читає «Вхідні» вказаних скриньок через Microsoft Graph. Потрібен адміністратор Microsoft 365.

1. [entra.microsoft.com](https://entra.microsoft.com) → **App registrations** → **New registration** (назва, наприклад, «Статистика звернень»).
2. На сторінці застосунку скопіюйте **Directory (tenant) ID** → `OUTLOOK_TENANT_ID` і **Application (client) ID** → `OUTLOOK_CLIENT_ID`.
3. **Certificates & secrets** → **New client secret** → значення (Value) → `OUTLOOK_CLIENT_SECRET`.
4. **API permissions** → **Add a permission** → Microsoft Graph → **Application permissions** → `Mail.Read` → **Grant admin consent**.
5. Рекомендовано обмежити доступ лише скриньками підтримки
   ([Application access policy / RBAC for Applications в Exchange Online](https://learn.microsoft.com/graph/auth-limit-mailbox-access)).
6. Змінні: `OUTLOOK_ENABLED=true`, `OUTLOOK_MAILBOXES=support@компанія.ua` (кілька — через кому),
   `OUTLOOK_STAFF_DOMAINS=компанія.ua` (листи з цих доменів не створюють звернень).

## Telegram

1. У Telegram відкрийте **@BotFather** → `/newbot` → отримайте токен → `TELEGRAM_BOT_TOKEN`.
2. Щоб бот бачив усі повідомлення в групах: @BotFather → `/mybots` → бот → **Bot Settings** → **Group Privacy** → **Turn off**.
3. Додайте бота в чати підтримки із закладами. Клієнти також можуть писати боту напряму.
4. `TELEGRAM_STAFF_USERNAMES` — логіни співробітників без `@` через кому: їхні повідомлення не рахуються як звернення,
   а підставляють менеджера.
5. `TELEGRAM_ENABLED=true`. Програма забирає нові повідомлення раз на 10 хв (або кнопкою «Запустити зараз»).

Обмеження Telegram: бот бачить лише повідомлення, надіслані **після** його додавання в чат, і лише за останні 24 години
до першого запуску. Якщо в бота вже налаштовано вебхук в іншій системі, забирати повідомлення паралельно не вийде.

## Viber

1. Створіть бота на [partners.viber.com](https://partners.viber.com) → скопіюйте **токен** → `VIBER_AUTH_TOKEN`.
   `VIBER_BOT_NAME` — як підписати чат у статистиці.
2. `VIBER_ENABLED=true`, перезапуск.
3. Сторінка **Синхронізація** → картка Viber → **«Зареєструвати вебхук у Viber»**.
   Viber надсилатиме повідомлення на `https://<ваш-сайт>/webhooks/viber` (адреса має бути публічною і з HTTPS —
   Render це забезпечує).
4. Напишіть боту — у картці з'явиться «Остання подія», а в списку — нове звернення з джерелом Viber.

Кожен запит від Viber перевіряється підписом (HMAC з вашим токеном), підроблені відхиляються.
Безкоштовний план Render засинає без відвідувань — повідомлення, надіслані поки сервіс прокидається, Viber повторить.

## WhatsApp (Business Cloud API)

Потрібні Meta Business-акаунт і номер, підключений до WhatsApp Business Platform.

1. [developers.facebook.com](https://developers.facebook.com) → **My Apps** → застосунок типу **Business** → додайте продукт **WhatsApp**.
2. **App settings → Basic** → **App secret** → `WHATSAPP_APP_SECRET`.
3. Придумайте довгий випадковий рядок → `WHATSAPP_VERIFY_TOKEN`. `WHATSAPP_ENABLED=true`, перезапуск.
4. **WhatsApp → Configuration → Webhook → Edit**: Callback URL `https://<ваш-сайт>/webhooks/whatsapp`,
   Verify token — той самий рядок → **Verify and save**. Далі **Manage** → підписка на поле `messages`.
5. Напишіть на номер компанії — з'явиться звернення з джерелом WhatsApp (телефон клієнта підставиться автоматично).

Кожен запит перевіряється підписом `X-Hub-Signature-256` (HMAC з App secret).
