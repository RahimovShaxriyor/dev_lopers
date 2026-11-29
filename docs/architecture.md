# Архитектура

## Обзор

```mermaid
flowchart LR
    client([Клиент]) -->|/api/**| gw[api-gateway :8080]
    gw --> ev[event-service :8081]
    gw --> st[seat-service :8082]
    gw --> bk[booking-service :8083]
    gw --> pm[payment-service :8084]
    gw --> tk[ticket-service :8085]
    gw --> id[identity-service :8086]
    gw --- rd[(Redis: rate limit)]

    st -.->|GET /internal/events/id, ids| ev
    tk -.->|GET /internal/events/id owner| ev
    bk -.->|/internal/seats/** hold, extend, sell, release, return| st
    bk -.->|/internal/tickets issue, cancel| tk
    bk -.->|/internal/events/id, cancelled| ev
    bk -.->|/internal/payments/id/refund| pm
    pm -.->|/internal/bookings/** get, start-payment, release-payment, confirm| bk

    ev --- evdb[(event_db)]
    st --- stdb[(seat_db)]
    bk --- bkdb[(booking_db)]
    pm --- pmdb[(payment_db)]
    tk --- tkdb[(ticket_db)]
    id --- iddb[(identity_db)]
```

- Сплошные стрелки — внешний API через gateway. Пунктир — синхронные вызовы сервис→сервис (REST, `RestClient`).
- Пути `/internal/**` gateway **не маршрутизирует**: снаружи нельзя заблокировать/продать место или выпустить билет.
  Кроме того, `/internal/**` принимает только сервисный токен (роль `SERVICE`) и только от тех сервисов, которым
  этот путь нужен (allow-list, ADR 0010): например, `/internal/bookings/**` вызывает только payment-service.
- Каждый запрос `/api/**` (кроме входа и чтения мероприятий/мест) несёт JWT. Его проверяют и gateway, и сервис
  (подпись RS256 по JWKS identity-service, `exp`, `iss`, `aud`). Подробнее: [security.md](security.md).
- У каждого сервиса свой сервер PostgreSQL (`postgres-event`, `postgres-seat`, `postgres-booking`, `postgres-payment`,
  `postgres-ticket`, `postgres-identity`): свой volume, `mem_limit`, healthcheck. На сервере — одна база `<svc>_db`,
  владелец — роль `<svc>_user` без прав суперпользователя (её создаёт `infra/postgres/service-init/01-create-app-db.sh`),
  `CONNECT` отозван у `PUBLIC`. Сервис не знает адреса и пароля чужой базы; падение или рестарт одной базы
  останавливает только её сервис: остальные работают, вызовы этого сервиса получают `503` (`DATABASE_UNAVAILABLE`,
  если упала только база, — через 5 с, `connection-timeout` Hikari). Порты баз наружу не публикуются.
- Бэкап — `scripts/backup-db.sh [сервис|all]` (pg_dump по базе, хранятся последние 7), восстановление одной базы —
  `scripts/restore-db.sh <сервис> <файл>`. Переход со старого общего сервера — `scripts/migrate-to-db-per-service.sh`.
- Без Kafka/Eureka/Kubernetes на первом этапе (адреса сервисов — переменные окружения).

## Ключевые решения

| # | Решение | Почему |
|---|---|---|
| D1 | `booking-service` — оркестратор: оплата → подтверждение брони → продажа места → выпуск билета, синхронный REST | Простой и отлаживаемый поток для первого этапа |
| D2 | Защита от двойного бронирования: атомарный условный `UPDATE ... WHERE status='AVAILABLE'` + `@Version` + ограничения БД | Проверка и изменение в одном SQL-операторе, без долгих блокировок |
| D3 | ~~Пользователь в заголовке `X-User-Id`~~ → с этапа 2: JWT RS256 от identity-service, пользователь = `sub` токена | ADR 0006–0008 |
| D4 | Ошибки: стабильный `code` + английский `detail` (Problem Details, RFC 9457) | Клиент опирается на `code`; переводы — позже |
| D5 | Spring Boot 4.1.3 + Spring Cloud 2025.1.5 | Официальная совместимость 2025.1.x: Boot `>=4.0.0 <4.2.0-M1` (start.spring.io) |
| D6 | Деньги — `long` в тийинах, время — UTC `timestamptz` | Нет ошибок округления и часовых поясов |
| D7 | Возврат брони и отмена мероприятия: booking-service опрашивает event-service (`/internal/events/cancelled`), шаги возврата повторяются job'ом | Нет брокера; таблица броней сама хранит, что осталось сделать (ADR 0011) |

Подробные решения — в [docs/decisions/](decisions/).

## Защита от одновременного бронирования (D2)

```sql
UPDATE seats
SET status = 'HELD', hold_token = :token, held_until = :until, version = version + 1
WHERE id = :seatId
  AND (status = 'AVAILABLE'
       OR (status = 'HELD' AND (held_until < :now - grace OR hold_token = :token)));
```

`grace` (30 с, `seat.hold-grace` = `booking.expiry.grace`): истёкший hold считается свободным только через 30 с
после дедлайна. Так оплата, начатая за секунду до дедлайна, успевает продать место, а не получает возврат.

PostgreSQL блокирует строку на время `UPDATE`. Второй параллельный запрос ждёт, затем заново проверяет `WHERE`
и обновляет 0 строк → сервис отвечает `409 SEAT_NOT_AVAILABLE`. Уровни защиты:

1. **seat-service**: атомарный `UPDATE` (выше) + `CHECK`-ограничение согласованности `status/hold_token/held_until`.
2. **booking-service**: частичный уникальный индекс `UNIQUE (seat_id) WHERE status IN ('PENDING','CONFIRMED')`.
3. **payment-service**: `UNIQUE (user_id, idempotency_key)` и `UNIQUE (booking_id) WHERE status IN ('PENDING','SUCCESS')`.
4. **ticket-service**: `UNIQUE (booking_id)` — ровно один билет на бронь.

Проверено тестами: 100 параллельных hold в `SeatHoldConcurrencyIntegrationTest` (успех ровно 1) и
10 параллельных бронирований через gateway в `scripts/e2e-smoke.sh` (1 × 201, 9 × 409).

## Сквозной сценарий

```mermaid
sequenceDiagram
    autonumber
    participant C as Клиент
    participant B as booking
    participant S as seat
    participant P as payment
    participant T as ticket
    C->>B: POST /api/bookings {seatId}
    B->>S: POST /internal/seats/{id}/hold {holdToken, heldUntil}
    S-->>B: 200 (или 409 SEAT_NOT_AVAILABLE)
    B-->>C: 201 PENDING, expiresAt
    C->>P: POST /api/payments (Idempotency-Key)
    P->>B: GET /internal/bookings/{id} (сумма берётся из брони)
    P->>B: POST /internal/bookings/{id}/start-payment {paymentId}
    B->>S: POST /internal/seats/{id}/extend (тот же holdToken, now + 15 мин)
    B->>B: привязать платёж, продлить бронь (больше нельзя отменить/просрочить)
    P->>P: провайдер (ключ payment-<id>): SUCCESS / FAILED (→ release-payment) / нет ответа (PENDING → сверка)
    P->>B: POST /internal/bookings/{id}/confirm {paymentId}
    B->>S: POST /internal/seats/{id}/sell
    B->>T: POST /internal/tickets (идемпотентно по bookingId)
    B-->>P: 200 CONFIRMED
    P-->>C: 201 SUCCESS, bookingConfirmed=true
    C->>T: GET /api/tickets/{ticketId}
```

## Статусы

| Сущность | Статусы | Переходы |
|---|---|---|
| Seat | `AVAILABLE`, `HELD`, `SOLD` | AVAILABLE→HELD (hold), HELD→SOLD (sell), HELD→AVAILABLE (release / истечение) |
| Booking | `PENDING`, `CONFIRMED`, `CANCELLED`, `EXPIRED` | PENDING→CONFIRMED (оплата), PENDING→CANCELLED (отмена до оплаты), PENDING→EXPIRED (job / место потеряно) |
| Payment | `PENDING`, `SUCCESS`, `FAILED`, `REFUND_PENDING`, `REFUNDED` (+ флаг `needs_attention`) | PENDING→SUCCESS/FAILED (провайдер или сверка), PENDING→FAILED (бронь отказала в start-payment), SUCCESS→REFUND_PENDING→REFUNDED (бронь нельзя подтвердить; REFUNDED только после ответа провайдера) |
| Ticket | `VALID`, `USED`, `CANCELLED` | сейчас выпускается только VALID (USED/CANCELLED — следующий этап) |

## Сбои и повторы

| Ситуация | Что происходит |
|---|---|
| Повтор `POST /api/payments` с тем же `Idempotency-Key` | Возвращается тот же платёж (200), повторного списания нет |
| Тот же ключ для другой брони | `422 IDEMPOTENCY_KEY_REUSED` |
| Оплата прошла, booking-service недоступен | `503 BOOKING_CONFIRMATION_PENDING`; `PaymentRecoveryJob` повторяет подтверждение с back-off (30 с, 1, 2, 4 … 30 мин), клиент тоже может повторить запрос с тем же ключом; после 10 попыток — `needs_attention` + лог `NEEDS_ATTENTION` |
| Провайдер не ответил (таймаут) | Платёж `PENDING` (201); повтор с тем же ключом или job через 1 мин спрашивает провайдера по ключу → `SUCCESS`/`FAILED`; провайдер не знает платёж 10 мин → `FAILED PROVIDER_NO_ANSWER` |
| Возврат не прошёл | Платёж `REFUND_PENDING`, job повторяет возврат с тем же ключом, `REFUNDED` — только после успеха |
| Оплата дольше hold (3-D Secure) | start-payment продлил бронь и hold до 15 мин (не дальше 25 мин от создания брони) — место не теряется |
| Место продано, но билет не выпущен | ticket-service недоступен → `503 TICKET_SERVICE_UNAVAILABLE`, job повторяет; ticket-service отказал (4xx) → `422 TICKET_ISSUE_REJECTED`, платёж сразу `needs_attention` (не возврат и не бесконечный повтор) |
| Таймаут при hold места | booking освобождает возможный hold по своему токену и отвечает 503 |
| Оплата прошла, но бронь истекла / место потеряно | Mock-возврат, платёж `REFUNDED` с причиной (`BOOKING_EXPIRED`) |
| Не удалось сохранить бронь после hold | Место освобождается (компенсация) |
| Бронь не оплачена вовремя | `BookingExpiryJob` (каждые 30 с, grace 30 с) → `EXPIRED` + release места; `SeatHoldExpiryJob` (тот же grace) освобождает просроченные hold |
| Контейнер сервиса пересоздан (новый IP) | gateway кэширует DNS не дольше 5 с (`HttpClientConfig`) и сам переключается на новый адрес |
| Сервис недоступен для gateway | `503 SERVICE_UNAVAILABLE` в том же JSON-формате |

HTTP-вызовы никогда не выполняются внутри транзакции БД. Таймауты клиентов: connect 2 с, read 5 с
(booking→seat/ticket — 10 с, т.к. seat сам вызывает event; payment→booking — 15 с, т.к. подтверждение вызывает seat и ticket).

## Модуль common

Технический код, общий для MVC-сервисов (без бизнес-логики): исключения и `GlobalExceptionHandler` (Problem Details),
`Clock`, `DownstreamErrors`, `RestClients`. Подключается автоматически (auto-configuration). См. [ADR 0005](decisions/0005-common-module.md).

## Структура сервиса

```
uz.devlopers.<service>
├── controller   REST-контроллеры (публичные /api/** и внутренние /internal/**)
├── service      бизнес-логика, фоновые задачи
├── repository   Spring Data JPA (условные UPDATE — здесь)
├── entity       JPA-сущности (наружу не отдаются)
├── dto          request/response records с Bean Validation
├── mapper       entity → DTO
├── config       RestClient-бины, планировщик
└── client       HTTP-клиенты других сервисов (seat: EventClient; booking: SeatClient, TicketClient; payment: BookingClient)
```
