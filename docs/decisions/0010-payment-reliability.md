# 0010. Надёжность оплаты: двухфазный старт, сверка PENDING, повторы с back-off

**Контекст (аудит 2026-11-28, этап 3).**
- Если провайдер не ответил (таймаут) или платёж не сохранился после списания, он навсегда оставался `PENDING`:
  его не обрабатывал ни один job, а `UNIQUE (booking_id) WHERE status IN ('PENDING','SUCCESS')` блокировал новые попытки.
- Статус `REFUNDED` ставился **до** вызова провайдера: при сбое возврата деньги не возвращались и повтора не было.
- Деньги списывались до того, как бронь «узнавала» о платеже. Медленная оплата (3-D Secure, минуты) получала
  списание и сразу возврат: hold места не продлевался. payment-service сравнивал `expiresAt` брони со своими часами.
- Постоянный отказ (например, `409 TICKET_BOOKING_MISMATCH` от ticket-service после продажи места) превращался в 503
  и повторялся бесконечно.
- `UNIQUE (idempotency_key)` был глобальным: ключ одного пользователя мешал другому.
- Любой сервисный токен мог вызвать любой `/internal/**`.

**Решения.**

1. **Двухфазная оплата.** До списания payment-service вызывает `POST /internal/bookings/{id}/start-payment {paymentId}`.
   booking-service по **своим** часам проверяет, что бронь `PENDING`, свободна и не истекла, продлевает hold места
   тем же токеном (`POST /internal/seats/{id}/extend`) и бронь до `now + booking.payment.window` (15 мин), но не дальше
   `createdAt + booking.payment.max-hold` (25 мин; не больше `seat.max-hold-duration` = 30 мин), и привязывает платёж.
   Только потом списание. Отказ провайдера → `FAILED` и `POST /internal/bookings/{id}/release-payment` (бронь снова
   можно оплатить, отменить или она истечёт). Отказ start-payment → `FAILED` без списания (409 с кодом брони).
2. **Неизвестный исход списания.** Исключение провайдера = исход неизвестен: платёж остаётся `PENDING`
   (клиент получает 201 `PENDING`). Провайдер получает наш ключ `payment-<id>` и умеет ответить по нему
   (`PaymentProvider.status(key)`). Сверка: повтор запроса с тем же `Idempotency-Key` или `PaymentRecoveryJob`
   (через `pending-check-after` = 1 мин). Провайдер не знает платёж дольше `pending-give-up-after` (10 мин) → `FAILED`
   (`PROVIDER_NO_ANSWER`). Если списание всё же придёт позже, платёж уходит в возврат (`LATE_CHARGE`).
3. **Возврат.** `SUCCESS` → `REFUND_PENDING` (условный UPDATE, один победитель) → вызов провайдера с ключом
   `refund-<id>` (повтор безопасен) → `REFUNDED` только после успеха. Неудачный возврат повторяется в фоне.
4. **Повторы.** У платежа `retry_count`, `next_retry_at`, `needs_attention`. Один job берёт платежи с
   `next_retry_at <= now` и делает шаг по статусу: `PENDING` — сверка, `SUCCESS` без подтверждения — confirm,
   `FAILED` — release брони, `REFUND_PENDING` — возврат. Задержка `base-delay · 2^(n-1)`, не больше `max-delay`
   (30 с … 30 мин). После `max-attempts` (10) или сразу при постоянной ошибке (422 от booking-service,
   например `TICKET_ISSUE_REJECTED`) — `needs_attention = true`, в лог `ERROR NEEDS_ATTENTION payment=...`
   (метрика — этап 6). Деньги при этом не возвращаются автоматически: место уже продано, решает человек.
   booking-service: отказ ticket-service после продажи места → `422 TICKET_ISSUE_REJECTED` (не 409/404 — они
   запускают возврат, и не 503 — он повторяется); `markConfirmed` вернул 0 строк и бронь не подтверждена этим
   платежом → `503 BOOKING_CONFIRMATION_CONFLICT`.
5. **Таймауты.** booking → seat: 10 с (hold вызывает event-service: 2 + 5 с), booking → ticket: 5 с. Подтверждение
   брони ≤ (2+10) + (2+5) = 19 с, плюс изредка до 7 с на новый сервисный токен = 26 с. payment → booking: 30 с (было 15 с —
   медленное, но успешное подтверждение превращалось в 503 и повтор). gateway ждёт 20 с: если пользователь получил
   504, повтор с тем же ключом вернёт результат без второго списания.
6. **Идемпотентность по пользователю:** `UNIQUE (user_id, idempotency_key)`, поиск по паре.
7. **Allow-list для `/internal/**`.** Сервисный токен имеет `sub = service:<clientId>`. Каждый сервис указывает,
   кому можно вызывать его внутренние пути (`ServiceSecurity.serviceClients(...)`): `/internal/bookings/**` —
   только payment-service; `/internal/seats/**` и `/internal/tickets/**` — только booking-service;
   `/internal/events/**` — seat-service и ticket-service. Чужой сервис получает 403.
8. **Индексы:** `payments (next_retry_at) WHERE next_retry_at IS NOT NULL AND needs_attention = false`,
   `bookings (event_id, status)`, `tickets (user_id)`, `tickets (event_id)`. Отдельный индекс `payments (user_id)` не нужен:
   его покрывает `UNIQUE (user_id, idempotency_key)`.

**Последствия.**
- Пока оплата идёт, место держится до 25 минут от создания брони; повторные отказы карты не продлевают hold бесконечно.
- Клиент может получить `PENDING` (провайдер не ответил) — нужно опрашивать бронь/платёж (фронтенд уже ждёт
  подтверждения брони до 2 минут; отображение `PENDING`/`REFUND_PENDING` — этап 7).
- `FAILED` с причиной `BOOKING_SERVICE_UNAVAILABLE` / `BOOKING_EXPIRED` теперь возможен до списания: такой ключ
  повторять бессмысленно, нужен новый.
- Mock-провайдер хранит результаты в памяти: после рестарта payment-service сверка старого `PENDING` не найдёт
  списание и через 10 минут пометит его `FAILED`. Для реального провайдера `status(key)` — его API.
- Заменяет `PaymentConfirmationRetryJob` (ADR 0001) на `PaymentRecoveryJob`. `attachPayment` в confirm оставлен для
  платежей, начатых до start-payment; grace из ADR 0004 по-прежнему действует для истечения брони и hold.
