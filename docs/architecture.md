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

    st -.->|GET /internal/events/id| ev
    tk -.->|GET /internal/events/id owner| ev
    bk -.->|/internal/seats/** hold, sell, release| st
    bk -.->|/internal/tickets issue| tk
    pm -.->|/internal/bookings/** get, confirm| bk

    ev --- evdb[(event_db)]
    st --- stdb[(seat_db)]
    bk --- bkdb[(booking_db)]
    pm --- pmdb[(payment_db)]
    tk --- tkdb[(ticket_db)]
    id --- iddb[(identity_db)]
```

- Сплошные стрелки — внешний API через gateway. Пунктир — синхронные вызовы сервис→сервис (REST, `RestClient`).
- Пути `/internal/**` gateway **не маршрутизирует**: снаружи нельзя заблокировать/продать место или выпустить билет.
  Кроме того, `/internal/**` принимает только сервисный токен (роль `SERVICE`).
- Каждый запрос `/api/**` (кроме входа и чтения мероприятий/мест) несёт JWT. Его проверяют и gateway, и сервис
  (подпись RS256 по JWKS identity-service, `exp`, `iss`, `aud`). Подробнее: [security.md](security.md).
- Один контейнер PostgreSQL, но 6 отдельных баз и 6 отдельных пользователей. `CONNECT` к базе отозван у `PUBLIC`,
  поэтому сервис физически не может прочитать чужую базу (проверено: `event_user` → `seat_db` = `permission denied`).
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
3. **payment-service**: `UNIQUE (idempotency_key)` и `UNIQUE (booking_id) WHERE status IN ('PENDING','SUCCESS')`.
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
    P->>P: mock-провайдер: SUCCESS / FAILED
    P->>B: POST /internal/bookings/{id}/confirm {paymentId}
    B->>B: attach payment (больше нельзя отменить/просрочить)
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
| Payment | `PENDING`, `SUCCESS`, `FAILED`, `REFUNDED` | PENDING→SUCCESS/FAILED (провайдер), SUCCESS→REFUNDED (бронь нельзя подтвердить) |
| Ticket | `VALID`, `USED`, `CANCELLED` | сейчас выпускается только VALID (USED/CANCELLED — следующий этап) |

## Сбои и повторы

| Ситуация | Что происходит |
|---|---|
| Повтор `POST /api/payments` с тем же `Idempotency-Key` | Возвращается тот же платёж (200), повторного списания нет |
| Тот же ключ для другой брони | `422 IDEMPOTENCY_KEY_REUSED` |
| Оплата прошла, booking-service недоступен | `503 BOOKING_CONFIRMATION_PENDING`; `PaymentConfirmationRetryJob` (каждые 30 с) сам повторяет подтверждение, клиент тоже может повторить запрос с тем же ключом |
| Место продано, но билет не выпущен | booking отвечает `503 TICKET_ISSUE_FAILED` (повторяемая ошибка, не возврат); retry-job завершает подтверждение |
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
