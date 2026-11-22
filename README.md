# Ticket Booking System (Chipta bron qilish) — Dev_lopers

Микросервисная система бронирования билетов на мероприятия: мероприятия, места, бронирование,
тестовая оплата и электронные билеты с QR-токеном.

**Стек:** Java 21 · Spring Boot 4.1.3 · Spring Cloud 2025.1.5 (Gateway) · Spring Data JPA / Hibernate 7 ·
PostgreSQL 17 · Flyway · Jakarta Validation · Actuator · Docker Compose · JUnit 5 / Mockito / Testcontainers 2 ·
GitHub Actions.

## Сервисы

| Сервис | Порт | Ответственность | База данных |
|---|---|---|---|
| `api-gateway` | 8080 | Единая точка входа, маршрутизация `/api/**`, единый формат ошибок | — |
| `event-service` | 8081 | Мероприятия: создание, список, просмотр, изменение | `event_db` |
| `seat-service` | 8082 | Места, доступность, временная блокировка (hold), продажа | `seat_db` |
| `booking-service` | 8083 | Бронирования, оркестрация сценария, истечение брони | `booking_db` |
| `payment-service` | 8084 | Платежи (mock-провайдер), идемпотентность, возврат | `payment_db` |
| `ticket-service` | 8085 | Электронные билеты, QR-токен, проверка билета | `ticket_db` |

Подробнее: [docs/architecture.md](docs/architecture.md) · API: [docs/api.md](docs/api.md) ·
План: [docs/development-plan.md](docs/development-plan.md) · Тесты: [docs/testing.md](docs/testing.md) · ADR: [docs/decisions/](docs/decisions/) · Примеры запросов: [docs/http/](docs/http/)

## Требования

- JDK 21 (для локальной сборки; Maven ставить не нужно — используется Maven Wrapper `./mvnw`)
- Docker Desktop (или Docker Engine) с Docker Compose v2
- Для smoke-теста: `curl` и `jq`

## Быстрый старт (всё в Docker)

```bash
cp .env.example .env          # затем ОБЯЗАТЕЛЬНО поменяйте пароли в .env
docker compose up -d --build  # первая сборка занимает несколько минут
docker compose ps             # все контейнеры должны быть (healthy)
curl http://localhost:8080/actuator/health
```

Если порт 8080 занят — укажите другой в `.env`: `GATEWAY_HOST_PORT=8090`.

Остановить: `docker compose down` · Остановить и удалить данные БД: `docker compose down -v`.

С профилем `dev` (по умолчанию в `.env.example`) автоматически создаются демо-данные:
3 мероприятия (ID 1, 2 — `PUBLISHED`, ID 3 — `DRAFT`) и по 10 мест для мероприятий 1 и 2.

## Проверка сценария

Полный сквозной сценарий через gateway (создать мероприятие → места → бронь → оплата → билет,
плюс 10 одновременных броней одного места):

```bash
./scripts/e2e-smoke.sh                               # gateway на :8080
BASE_URL=http://localhost:8090 ./scripts/e2e-smoke.sh
```

Вручную (тот же сценарий):

```bash
GW=http://localhost:8080
# 1. Мероприятие
curl -s -X POST $GW/api/events -H 'Content-Type: application/json' \
  -d '{"title":"Jazz Night","venue":"Tashkent","startsAt":"2027-01-20T19:00:00+05:00","status":"PUBLISHED"}'
# 2. Места (цена в тийинах: 15000000 = 150 000 сум)
curl -s -X POST $GW/api/seats -H 'Content-Type: application/json' \
  -d '{"eventId":4,"seats":[{"rowLabel":"A","seatNumber":1,"priceMinor":15000000}]}'
# 3. Доступные места
curl -s "$GW/api/seats?eventId=4&availableOnly=true"
# 4. Бронь (пользователь передаётся заголовком X-User-Id)
curl -s -X POST $GW/api/bookings -H 'Content-Type: application/json' -H 'X-User-Id: alice' -d '{"seatId":21}'
# 5-6. Оплата: подтверждает бронь и выпускает билет
curl -s -X POST $GW/api/payments -H 'Content-Type: application/json' -H 'X-User-Id: alice' \
  -H 'Idempotency-Key: 7d1c0c9e-1' -d '{"bookingId":1,"cardToken":"tok_success"}'
# 7. Бронь CONFIRMED, в ней ticketId
curl -s $GW/api/bookings/1 -H 'X-User-Id: alice'
# 8. Билет
curl -s $GW/api/tickets/<ticketId>
```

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
   `SPRING_PROFILES_ACTIVE=dev` (для event/seat — демо-данные).
   Адреса других сервисов по умолчанию — `http://localhost:808x`.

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
├── ticket-service/         ┘  Dockerfile
├── infra/postgres/init/    создание баз и пользователей при первом старте PostgreSQL
├── scripts/e2e-smoke.sh    сквозной smoke-тест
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
