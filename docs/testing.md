# Тестирование

## Как запускать

```bash
./mvnw clean verify                       # все модули: unit + integration (нужен Docker)
./mvnw -pl seat-service -am verify        # один сервис (флаг -am собирает и модуль common)
docker compose up -d --build --wait && ./scripts/e2e-smoke.sh   # сквозной сценарий
```

## Что покрыто (backend: 108 тестов, проверено 2026-11-23)

| Модуль | Тесты | Что проверяют |
|---|---|---|
| common | `ServiceTokenInterceptorTest` (7) | кэш сервисного токена, новый токен после 401 (поздний 401 не стирает новый токен), identity-service недоступен, быстрый отказ после ошибки (отсчёт после медленного вызова), использование ещё действующего токена |
| api-gateway | `ApiGatewayRoutingTest` (14), `RateLimitFailOpenTest` (1), `RateLimitsClientIpTest` (3) | маршрутизация, ошибки в едином формате, `/internal/**` закрыт, 401 без токена, `X-User-*` из токена (клиентские удаляются), 6 видов плохих токенов, случайные `kid` без лишних загрузок JWKS, `/api/auth/**` игнорирует токен, 429 (в т.ч. для `/api/%61uth/**`), лимит пользователя не пропускает запрос в сервис, работа без Redis |
| identity-service | `IdentityIntegrationTest` (10, в т.ч. режим HttpOnly cookie), `RefreshTokenConcurrencyIntegrationTest` (2: без grace — 1 успех из 20; с grace — все вкладки получают токен), `JwtKeyConfigTest` (2) | регистрация/вход, ротация и кража refresh, logout, роли, сервисный токен, JWKS, подделка/просрочка/чужие `iss`,`aud`; **20 параллельных refresh → 1 успех** |
| event-service | `EventControllerIntegrationTest` (7), `EventServiceTest` (3) | CRUD, финальные статусы, валидация, пагинация, 401/403 по ролям |
| seat-service | `SeatControllerIntegrationTest` (11), `SeatHoldConcurrencyIntegrationTest` (1), `SeatServiceTest` (4) | hold/sell/release, grace, роли, `/internal/**` только для SERVICE, **100 параллельных hold → 1 успех** |
| booking-service | `BookingIntegrationTest` (12), `BookingServiceTest` (3), `BookingConfirmationServiceTest` (4) | жизненный цикл, владелец, подделанный `X-User-Id` игнорируется, истечение, потеря места, повторы |
| payment-service | `PaymentIntegrationTest` (14), `MockPaymentProviderTest` (2) | идемпотентность, параллельные запросы с одним ключом, возврат, retry-job, 401 |
| ticket-service | `TicketControllerIntegrationTest` (10), `QrTokensTest` (4), `TicketMapperTest` (4) | идемпотентный выпуск, QR-токен (HMAC, в БД только хеш), одноразовая проверка (повтор → `TICKET_ALREADY_USED`, 8 параллельных сканов → ровно один успех), чужое событие → `WRONG_EVENT`, владелец/ADMIN, проверка QR только ORGANIZER/ADMIN |

Тесты сервисов создают пользователя через `TestJwts.user(id, roles...)` / `TestJwts.service(name)` (test-jar модуля
`common`). Настоящая подпись RS256 проверяется в тестах identity-service и gateway.

Integration-тесты используют настоящий PostgreSQL 17 (Testcontainers); соседние сервисы заменяются Mockito-моками.
`scripts/e2e-smoke.sh` проверяет весь сценарий через gateway на запущенной системе: роли, 401/403, чужие данные,
ротацию refresh-токена, 10 одновременных броней и лимит входа (429).

## Веб-сайт (`frontend/`)

- `npm test`: unit-тесты (API-клиент с обновлением токена, правила мест, форматирование, словари, тексты ошибок).
- `npm run e2e`: настоящий Chrome против запущенной системы. Проверяет регистрацию, выбор мест, бронь, отказ
  тестовой карты, успешную оплату, билеты с QR, сохранение сессии после перезагрузки и выход. Падает на ошибках
  консоли (в том числе на нарушениях CSP) и на горизонтальной прокрутке.
- В CI работает отдельная задача `frontend` (lint, типы, тесты, сборка), а e2e сайта запускается после
  `docker compose up`.

## Правила

- Падающий тест не отключается — исправляется код или тест с объяснением.
- Каждое новое бизнес-правило — тест на правило и на граничный случай.
- Конкурентные сценарии проверяются потоками с общим стартом (`CountDownLatch`) на реальной БД.
