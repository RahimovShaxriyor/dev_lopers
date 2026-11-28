# План развития

## Этап 1 — работающая основа (выполнен)

| Задача | Статус | Как проверено |
|---|---|---|
| Maven multi-module, Maven Wrapper, Java 21, Spring Boot 4.1.3, Spring Cloud 2025.1.5 | готово | `./mvnw verify` |
| event-service: создание, список, просмотр, изменение мероприятий | готово | `EventControllerIntegrationTest` |
| seat-service: места, доступность, hold/sell/release, истечение hold | готово | `SeatControllerIntegrationTest` |
| Защита от двойного бронирования | готово | `SeatHoldConcurrencyIntegrationTest` (100 потоков → 1 успех), smoke-тест (10 запросов → 1×201, 9×409) |
| booking-service: создание, просмотр, отмена, подтверждение, истечение | готово | `BookingIntegrationTest`, `BookingServiceTest` |
| payment-service: mock-провайдер, идемпотентность, возврат | готово | `PaymentIntegrationTest` (в т.ч. 8 параллельных запросов с одним ключом → 1 списание) |
| ticket-service: билет, QR-токен, проверка | готово | `TicketControllerIntegrationTest` |
| api-gateway: маршруты `/api/**`, единый формат ошибок, `/internal/**` закрыт | готово | `ApiGatewayRoutingTest` |
| Flyway-миграции, демо-данные в профиле `dev` | готово | запуск в Docker |
| Docker Compose: healthchecks, volume, отдельная БД и пользователь на сервис | готово | `docker compose up`, проверка `permission denied` для чужой БД |
| Сквозной сценарий (8 шагов) через gateway | готово | `scripts/e2e-smoke.sh` |
| GitHub Actions: сборка + тесты + compose + smoke | готово | `.github/workflows/ci.yml` |

## Известные ограничения

- ~~Нет аутентификации~~ — закрыто на этапе 2 (JWT, роли, сервисные токены).
- ~~Чтение билета не проверяет владельца~~ — закрыто на этапе 2 (владелец или `ADMIN`).
- Мероприятие может менять любой `ORGANIZER`, а не только его создатель: владение мероприятием появится на этапе 4.
- Нет смены пароля и списка пользователей для администратора (этап 4).
- Оплата: если процесс упадёт между созданием платежа (`PENDING`) и ответом провайдера, платёж останется `PENDING`
  (нужна сверка с провайдером). Если оплата заняла больше, чем осталось у hold, место может уйти другому —
  тогда выполняется возврат (`REFUNDED`).
- Если hold места выполнился после таймаута booking→seat, место остаётся HELD без брони до
  `heldUntil` + 30 с (~10,5 мин), затем освобождается cleanup-job.
- Статусы билета `USED`/`CANCELLED` есть в модели, но пока нет API для прохода на мероприятие (check-in).
- Сообщения ошибок на английском, клиент ориентируется на `code` (переводы uz/ru/en — позже).
- Нет списка «мои брони / мои билеты».

## Дорожная карта production readiness (утверждена 2026-11-22)

| Этап | Содержание | Статус |
|---|---|---|
| 1. Audit & Stabilization | перепроверка, SOLID-аудит, модуль `common`, разделение сервисов, 100-поточный тест, ADR | выполнен |
| 2. Security | identity-service, JWT RS256/JWKS, refresh-ротация, RBAC, сервисные токены, Redis rate limit, security-тесты | выполнен (2026-11-23), см. [security.md](security.md) |
| 3. Reliability | RabbitMQ, Transactional Outbox, идемпотентные consumers, DLQ | следующий |
| 4. Business | организаторы, категории, поиск, мои брони/билеты, возврат оплаченной брони, check-in | ожидает |
| 5. Frontend | Сайт на React + TS + Vite (дизайн Immersive), uz/ru/en, полный путь покупки, nginx в compose | выполнен в объёме текущего API (2026-11-23), см. [frontend/README.md](../frontend/README.md) |
| 6. Production | мониторинг, backup, CI, CONTRIBUTING/шаблоны, нагрузочные тесты | ожидает |

Ниже — исходный план этапа 1 (часть пунктов войдёт в этапы 2–6).

## Этап 2 — безопасность и надёжность

1. ~~Аутентификация~~ — выполнено (этап 2, собственный identity-service).
2. ~~Защита внутренних API~~ — выполнено (этап 2, сервисный токен).
3. Outbox + сообщения (сейчас вместо них — `PaymentRecoveryJob`, ADR 0010) (Kafka/RabbitMQ) вместо синхронного confirm: payment → booking → ticket.
4. Сверка (reconciliation) зависших `PENDING`-платежей с провайдером.
5. Check-in: `POST /api/tickets/{id}/use` (VALID → USED) с атомарным UPDATE.
6. Отмена оплаченной брони с возвратом денег и аннулированием билета.

## Этап 3 — продукт

1. Реальные платёжные провайдеры (Payme, Click, Uzum) за интерфейсом `PaymentProvider`.
2. Генерация изображения QR-кода и PDF-билета, отправка на email/Telegram.
3. Списки «мои брони», «мои билеты», поиск и фильтры мероприятий, категории и площадки.
4. Локализация сообщений (uz/ru/en) через `Accept-Language`.
5. Наблюдаемость: Micrometer + Prometheus/Grafana, трассировка (OpenTelemetry), correlation id через gateway.
6. Нагрузочное тестирование сценария бронирования одного популярного мероприятия.
