# Ticket Booking System (Chipta bron qilish) — Dev_lopers

Микросервисная система бронирования билетов на мероприятия: пользователи и роли, мероприятия, места,
бронирование, тестовая оплата и электронные билеты с QR-токеном.

**Стек:** Java 21 · Spring Boot 4.1.3 · Spring Cloud 2025.1.5 (Gateway) · Spring Data JPA / Hibernate 7 ·
Spring Security (JWT RS256 + JWKS) · PostgreSQL 17 · Redis 7 · Flyway · Jakarta Validation · Actuator · Docker Compose · JUnit 5 / Mockito / Testcontainers 2 ·
GitHub Actions.

## Сервисы

| Сервис | Порт | Ответственность | База данных |
|---|---|---|---|
| `api-gateway` | 8080 | Единая точка входа, проверка JWT, rate limiting, маршрутизация `/api/**`, единый формат ошибок | Redis (лимиты) |
| `event-service` | 8081 | Мероприятия: создание, список, просмотр, изменение | `event_db` |
| `seat-service` | 8082 | Места, доступность, временная блокировка (hold), продажа | `seat_db` |
| `booking-service` | 8083 | Бронирования, оркестрация сценария, истечение брони | `booking_db` |
| `payment-service` | 8084 | Платежи (mock-провайдер), идемпотентность, возврат | `payment_db` |
| `ticket-service` | 8085 | Электронные билеты, QR-токен, проверка билета | `ticket_db` |
| `identity-service` | 8086 | Регистрация, вход, роли USER/ORGANIZER/ADMIN, JWT и refresh-токены, JWKS, сервисные токены | `identity_db` |

Подробнее: [docs/architecture.md](docs/architecture.md) · API: [docs/api.md](docs/api.md) ·
Безопасность: [docs/security.md](docs/security.md) · План: [docs/development-plan.md](docs/development-plan.md) · Тесты: [docs/testing.md](docs/testing.md) · ADR: [docs/decisions/](docs/decisions/) · Примеры запросов: [docs/http/](docs/http/)

## Требования

- JDK 21 (для локальной сборки; Maven ставить не нужно — используется Maven Wrapper `./mvnw`)
- Docker Desktop (или Docker Engine) с Docker Compose v2
- Для smoke-теста: `curl` и `jq`

## Быстрый старт (всё в Docker)

```bash
cp .env.example .env          # затем ОБЯЗАТЕЛЬНО поменяйте пароли и секреты в .env
docker compose up -d --build  # первая сборка занимает несколько минут
docker compose ps             # все контейнеры должны быть (healthy)
curl http://localhost:8080/actuator/health
```

Если порт 8080 занят — укажите другой в `.env`: `GATEWAY_HOST_PORT=8090`.

Остановить: `docker compose down` · Остановить и удалить данные БД: `docker compose down -v`.

При первом старте создаётся администратор из `IDENTITY_ADMIN_EMAIL` / `IDENTITY_ADMIN_PASSWORD` (`.env`).
Токены подписываются временным ключом, который меняется при каждом рестарте identity-service. Постоянный ключ:
`./scripts/generate-jwt-key.sh` и `docker compose -f docker-compose.yml -f docker-compose.jwt-key.yml up -d`
(см. [docs/security.md](docs/security.md)).

**Обновление с этапа 1 на существующем volume** (база `identity_db` создаётся init-скриптом только на пустом volume):

```bash
docker compose up -d postgres
docker compose exec postgres sh /docker-entrypoint-initdb.d/01-create-databases.sh   # скрипт идемпотентный
docker compose up -d --build
```

С профилем `dev` (по умолчанию в `.env.example`) автоматически создаются демо-данные:
3 мероприятия (ID 1, 2 — `PUBLISHED`, ID 3 — `DRAFT`) и по 10 мест для мероприятий 1 и 2.

## Проверка сценария

Полный сквозной сценарий через gateway (пользователи и роли → мероприятие → места → бронь → оплата → билет,
проверки 401/403/чужих данных, ротация refresh-токена, 10 одновременных броней одного места, лимит входа).
Администратор берётся из `.env` (или `ADMIN_EMAIL`/`ADMIN_PASSWORD`):

```bash
./scripts/e2e-smoke.sh                               # gateway на :8080
BASE_URL=http://localhost:8090 ./scripts/e2e-smoke.sh
```

Вручную (тот же сценарий):

```bash
GW=http://localhost:8080
J='Content-Type: application/json'
# 0. Вход администратора; регистрация и вход пользователя
ADMIN=$(curl -s -X POST $GW/api/auth/login -H "$J" -d '{"email":"admin@example.com","password":"<из .env>"}' | jq -r .accessToken)
curl -s -X POST $GW/api/auth/register -H "$J" -d '{"email":"alice@example.com","password":"alice-password"}'
ALICE=$(curl -s -X POST $GW/api/auth/login -H "$J" -d '{"email":"alice@example.com","password":"alice-password"}' | jq -r .accessToken)
# 1. Мероприятие (ORGANIZER или ADMIN)
curl -s -X POST $GW/api/events -H "$J" -H "Authorization: Bearer $ADMIN" \
  -d '{"title":"Jazz Night","venue":"Tashkent","startsAt":"2027-01-20T19:00:00+05:00","status":"PUBLISHED"}'
# 2. Места (цена в тийинах: 15000000 = 150 000 сум)
curl -s -X POST $GW/api/seats -H "$J" -H "Authorization: Bearer $ADMIN" \
  -d '{"eventId":4,"seats":[{"rowLabel":"A","seatNumber":1,"priceMinor":15000000}]}'
# 3. Доступные места (без токена)
curl -s "$GW/api/seats?eventId=4&availableOnly=true"
# 4. Бронь (пользователь берётся из токена)
curl -s -X POST $GW/api/bookings -H "$J" -H "Authorization: Bearer $ALICE" -d '{"seatId":21}'
# 5-6. Оплата: подтверждает бронь и выпускает билет
curl -s -X POST $GW/api/payments -H "$J" -H "Authorization: Bearer $ALICE" \
  -H 'Idempotency-Key: 7d1c0c9e-1' -d '{"bookingId":1,"cardToken":"tok_success"}'
# 7. Бронь CONFIRMED, в ней ticketId
curl -s $GW/api/bookings/1 -H "Authorization: Bearer $ALICE"
# 8. Билет (только владелец или ADMIN)
curl -s $GW/api/tickets/<ticketId> -H "Authorization: Bearer $ALICE"
```

Access token живёт 15 минут, затем: `POST /api/auth/refresh {"refreshToken":"..."}`.

ID в примере подставьте из ответов. Тестовые карты mock-провайдера: `tok_success` — успех, `tok_fail` — отказ.

## Сборка и тесты локально

```bash
./mvnw verify                      # сборка + все тесты (нужен запущенный Docker для Testcontainers)
./mvnw -pl seat-service verify     # один сервис
```

Integration-тесты поднимают настоящий PostgreSQL через Testcontainers. Ключевой тест конкурентности:
`seat-service/.../SeatHoldConcurrencyIntegrationTest` — 100 потоков одновременно бронируют одно место,
успешен ровно один.

## Запуск одного сервиса из IDE

1. `docker compose up -d postgres` (PostgreSQL на `localhost:5433`, базы создаются автоматически).
2. Запустите `*Application` класс с переменными `DB_PASSWORD=<пароль сервиса из .env>` и
   `SPRING_PROFILES_ACTIVE=dev` (для event/seat — демо-данные). booking/payment дополнительно нужен
   `SERVICE_CLIENT_SECRET` (тот же, что `BOOKING_/PAYMENT_SERVICE_CLIENT_SECRET` у identity-service).
   Адреса других сервисов и JWKS по умолчанию — `http://localhost:808x`.

## Структура

```
Dev_lopers/
├── pom.xml                 родительский Maven POM (multi-module)
├── mvnw, .mvn/             Maven Wrapper
├── common/                 общий технический код MVC-сервисов (ошибки, Clock, RestClient) — без бизнес-логики
├── api-gateway/            Spring Cloud Gateway
├── event-service/          ┐
├── seat-service/           │  каждый сервис: controller, service, repository, entity,
├── booking-service/        │  dto, mapper, config, client (HTTP-клиенты соседних сервисов),
├── payment-service/        │  Flyway-миграции в src/main/resources/db/migration,
├── ticket-service/         │  Dockerfile
├── identity-service/       ┘  (пользователи, роли, JWT)
├── infra/postgres/init/    создание баз и пользователей при первом старте PostgreSQL
├── scripts/e2e-smoke.sh    сквозной smoke-тест
├── scripts/generate-jwt-key.sh  RSA-ключ подписи JWT для production
├── docs/                   архитектура, API, план, примеры HTTP-запросов
├── .github/workflows/      CI
├── docker-compose.yml
└── .env.example
```

## Важные правила проекта

- Каждый сервис владеет своей базой. У каждого сервиса свой пользователь PostgreSQL без доступа
  к чужим базам. Сервисы общаются только по HTTP.
- Схема БД — только Flyway (`ddl-auto=validate`), миграции не редактируются после попадания в `main`.
- Деньги — целые числа в минимальных единицах (`priceMinor`, `amountMinor` в тийинах), без float/double.
- Время — UTC (`Instant`, `timestamptz`); на вход принимается ISO-8601 со смещением.
- Наружу отдаются только DTO, никогда JPA-сущности.
- Все ошибки — в формате Problem Details (RFC 9457) с полем `code`.
- Пользователь — только из проверенного JWT (`sub`), никогда из заголовка или тела запроса.
- `/internal/**` — только с сервисным токеном (роль `SERVICE`), gateway их не маршрутизирует.
