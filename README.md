<div align="center">

# 🎟️ Chipta — Ticket Booking Platform

**Микросервисная платформа бронирования билетов на мероприятия**

*от выбора места до QR-билета — без двойных продаж, с безопасной оплатой и JWT-аутентификацией*

[![CI](https://github.com/RahimovShaxriyor/dev_lopers/actions/workflows/ci.yml/badge.svg)](https://github.com/RahimovShaxriyor/dev_lopers/actions/workflows/ci.yml)
![Java](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.3-6DB33F?logo=springboot&logoColor=white)
![Spring Cloud](https://img.shields.io/badge/Spring%20Cloud-2025.1.5-6DB33F?logo=spring&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-17-4169E1?logo=postgresql&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-7-DC382D?logo=redis&logoColor=white)
![Docker](https://img.shields.io/badge/Docker%20Compose-ready-2496ED?logo=docker&logoColor=white)
![Tests](https://img.shields.io/badge/tests-101%20passing-brightgreen)

[Возможности](#-возможности) ·
[Архитектура](#-архитектура) ·
[Быстрый старт](#-быстрый-старт) ·
[Безопасность](#-безопасность) ·
[Тесты](#-качество-и-тесты) ·
[API](docs/api.md) ·
[Дорожная карта](#-дорожная-карта)

</div>

---

## ✨ Возможности

| | |
|---|---|
| 🪑 **Никаких двойных продаж** | Атомарный условный `UPDATE` + ограничения БД: из **100 одновременных** попыток занять одно место успешна ровно одна |
| 💳 **Безопасная оплата** | Идемпотентность по `Idempotency-Key`, повтор подтверждения, автоматический возврат, если место потеряно |
| 🎫 **Электронные билеты** | Билет с 256-битным QR-токеном выпускается сразу после оплаты, проверка на входе |
| 🔐 **JWT-аутентификация** | Собственный identity-service: RS256 + JWKS, refresh-токены с ротацией и обнаружением кражи |
| 👥 **Роли** | `USER` бронирует, `ORGANIZER` создаёт мероприятия и проверяет билеты, `ADMIN` управляет ролями |
| 🛡️ **Защита в глубину** | Токен проверяют и gateway, и каждый сервис; внутренние API — только с сервисным токеном |
| 🚦 **Rate limiting** | Redis token bucket: по IP (до проверки токена) и по пользователю; строгий лимит на вход |
| ⏱️ **Временная бронь** | Место держится 10 минут, затем освобождается автоматически (с grace-периодом для оплаты) |
| 📦 **Изоляция данных** | У каждого сервиса своя база и свой пользователь PostgreSQL без доступа к чужим данным |

## 🏗 Архитектура

```mermaid
flowchart LR
    client([👤 Клиент]) -->|HTTPS /api/**| gw

    subgraph edge [Edge]
        gw[api-gateway<br/>JWT · rate limit · routing]
        redis[(Redis)]
        gw --- redis
    end

    subgraph services [Микросервисы]
        id[identity-service<br/>пользователи · роли · JWT]
        ev[event-service<br/>мероприятия]
        st[seat-service<br/>места · hold]
        bk[booking-service<br/>оркестратор брони]
        pm[payment-service<br/>оплата · возврат]
        tk[ticket-service<br/>билеты · QR]
    end

    gw --> id & ev & st & bk & pm & tk
    bk -.->|hold / sell / release| st
    bk -.->|выпуск билета| tk
    pm -.->|подтверждение брони| bk
    st -.->|статус мероприятия| ev

    id --- iddb[(identity_db)]
    ev --- evdb[(event_db)]
    st --- stdb[(seat_db)]
    bk --- bkdb[(booking_db)]
    pm --- pmdb[(payment_db)]
    tk --- tkdb[(ticket_db)]
```

<sub>Сплошные стрелки — внешний API через gateway. Пунктир — вызовы сервис → сервис по `/internal/**` с сервисным токеном (gateway их не маршрутизирует).</sub>

| Сервис | Порт | Ответственность | Хранилище |
|---|:---:|---|---|
| `api-gateway` | 8080 | Единая точка входа, проверка JWT, rate limiting, единый формат ошибок | Redis |
| `identity-service` | 8086 | Регистрация, вход, роли, access/refresh-токены, JWKS, сервисные токены | `identity_db` |
| `event-service` | 8081 | Мероприятия: создание, список, просмотр, изменение | `event_db` |
| `seat-service` | 8082 | Места, доступность, временная блокировка (hold), продажа | `seat_db` |
| `booking-service` | 8083 | Бронирования, оркестрация сценария, истечение брони | `booking_db` |
| `payment-service` | 8084 | Платежи (mock-провайдер), идемпотентность, возврат | `payment_db` |
| `ticket-service` | 8085 | Электронные билеты, QR-токен, проверка на входе | `ticket_db` |

### Путь покупки билета

```mermaid
sequenceDiagram
    autonumber
    actor U as Пользователь
    participant B as booking
    participant S as seat
    participant P as payment
    participant T as ticket
    U->>B: POST /api/bookings {seatId}
    B->>S: hold (атомарно, 10 мин)
    B-->>U: 201 PENDING
    U->>P: POST /api/payments (Idempotency-Key)
    P->>P: списание через провайдера
    P->>B: confirm
    B->>S: sell
    B->>T: выпуск билета
    P-->>U: 201 SUCCESS, бронь CONFIRMED
    U->>T: GET /api/tickets/{id} → QR-токен
```

## 🚀 Быстрый старт

> Нужен только **Docker** с Compose v2. Для локальной сборки ещё **JDK 21**. Maven ставить не нужно — есть `./mvnw`.

```bash
git clone https://github.com/RahimovShaxriyor/dev_lopers.git && cd dev_lopers
cp .env.example .env              # поменяйте пароли и секреты в .env
docker compose up -d --build --wait
./scripts/e2e-smoke.sh            # полный сценарий через gateway (нужны curl и jq)
```

Готово: gateway работает на `http://localhost:8080` (порт меняется через `GATEWAY_HOST_PORT` в `.env`).
При первом старте создаётся администратор из `IDENTITY_ADMIN_EMAIL` / `IDENTITY_ADMIN_PASSWORD`.
В профиле `dev` добавляются демо-мероприятия и места.

<details>
<summary><b>Попробовать вручную через curl</b></summary>

```bash
GW=http://localhost:8080; J='Content-Type: application/json'

# Вход администратора, регистрация и вход пользователя
ADMIN=$(curl -s -X POST $GW/api/auth/login -H "$J" -d '{"email":"admin@example.com","password":"<из .env>"}' | jq -r .accessToken)
curl -s -X POST $GW/api/auth/register -H "$J" -d '{"email":"alice@example.com","password":"alice-password"}'
ALICE=$(curl -s -X POST $GW/api/auth/login -H "$J" -d '{"email":"alice@example.com","password":"alice-password"}' | jq -r .accessToken)

# Мероприятие и места (ORGANIZER или ADMIN); цена в тийинах: 15000000 = 150 000 сум
curl -s -X POST $GW/api/events -H "$J" -H "Authorization: Bearer $ADMIN" \
  -d '{"title":"Jazz Night","venue":"Tashkent","startsAt":"2027-01-20T19:00:00+05:00","status":"PUBLISHED"}'
curl -s -X POST $GW/api/seats -H "$J" -H "Authorization: Bearer $ADMIN" \
  -d '{"eventId":4,"seats":[{"rowLabel":"A","seatNumber":1,"priceMinor":15000000}]}'

# Свободные места видны без входа
curl -s "$GW/api/seats?eventId=4&availableOnly=true"

# Бронь → оплата → билет
curl -s -X POST $GW/api/bookings -H "$J" -H "Authorization: Bearer $ALICE" -d '{"seatId":21}'
curl -s -X POST $GW/api/payments -H "$J" -H "Authorization: Bearer $ALICE" \
  -H 'Idempotency-Key: 7d1c0c9e-1' -d '{"bookingId":1,"cardToken":"tok_success"}'
curl -s $GW/api/bookings/1 -H "Authorization: Bearer $ALICE"          # CONFIRMED + ticketId
curl -s $GW/api/tickets/<ticketId> -H "Authorization: Bearer $ALICE"  # QR-токен
```

ID в примере подставьте из ответов.

- **Тестовые карты:** `tok_success` — успех, `tok_fail` — отказ.
- **Срок токена:** access token живёт 15 минут, затем `POST /api/auth/refresh {"refreshToken":"..."}`.
- **Готовые запросы** для IntelliJ и VS Code — в [docs/http/](docs/http/).

</details>

<details>
<summary><b>Постоянный ключ подписи JWT</b></summary>

По умолчанию токены подписываются временным ключом. Он меняется при каждом рестарте identity-service — для
разработки этого достаточно. Постоянный ключ:

```bash
./scripts/generate-jwt-key.sh
docker compose -f docker-compose.yml -f docker-compose.jwt-key.yml up -d
```

</details>

<details>
<summary><b>Обновление с этапа 1 на существующем volume</b></summary>

База `identity_db` создаётся init-скриптом только на пустом volume. Скрипт идемпотентный:

```bash
docker compose up -d postgres
docker compose exec postgres sh /docker-entrypoint-initdb.d/01-create-databases.sh
docker compose up -d --build
```

</details>

<details>
<summary><b>Запуск одного сервиса из IDE</b></summary>

1. `docker compose up -d postgres redis identity-service`.
2. Запустите класс `*Application` с переменными `DB_PASSWORD=<пароль сервиса из .env>` и `SPRING_PROFILES_ACTIVE=dev`.
3. Для booking-service и payment-service задайте ещё `SERVICE_CLIENT_SECRET` — тот же, что
   `BOOKING_SERVICE_CLIENT_SECRET` или `PAYMENT_SERVICE_CLIENT_SECRET` в `.env`.

Адреса других сервисов и JWKS по умолчанию — `http://localhost:808x`.

</details>

## 🔐 Безопасность

```mermaid
flowchart LR
    C([Клиент]) -->|Bearer JWT| G{api-gateway}
    G -->|"429 — лимит по IP"| X1[отказ]
    G -->|"401 — подпись, exp, iss, aud"| X2[отказ]
    G -->|токен + X-User-* из токена| S[сервис]
    S -->|"снова проверяет токен, userId = sub"| D[(своя БД)]
    S -->|сервисный токен, роль SERVICE| I["/internal/** другого сервиса"]
```

- **JWT RS256 + JWKS.** Проверяются подпись, `exp`, `iss` и `aud`. Персональных данных в токене нет.
- **Refresh-токены.** Ротация при каждом использовании. Повторное использование старого токена отзывает всю сессию.
  В БД хранится только SHA-256 токена.
- **Пользователь только из токена.** Заголовок `X-User-Id` от клиента удаляется. Чужие бронь, платёж и билет → `404`.
- **Пароли.** BCrypt. На неизвестный e-mail и неверный пароль ответ одинаковый и приходит за одинаковое время.
- **Rate limit.** На вход — 2 запроса в секунду с одного IP. Если Redis недоступен, система продолжает работать (fail-open).

Подробнее: [docs/security.md](docs/security.md). Решения: [ADR 0006–0008](docs/decisions/).

## 🧪 Качество и тесты

```bash
./mvnw clean verify          # 101 тестов: unit + integration на настоящем PostgreSQL и Redis (Testcontainers)
./scripts/e2e-smoke.sh       # сквозной сценарий на запущенной системе
```

| Что проверяется | Где |
|---|---|
| 100 параллельных броней одного места → 1 успех | `SeatHoldConcurrencyIntegrationTest` |
| 20 параллельных refresh одного токена → 1 успех | `RefreshTokenConcurrencyIntegrationTest` |
| 8 параллельных оплат с одним ключом → 1 списание | `PaymentIntegrationTest` |
| Поддельная подпись, просрочка, чужие `iss`/`aud`, случайный `kid` | `ApiGatewayRoutingTest`, `IdentityIntegrationTest` |
| 401 / 403 / чужие данные во всех сервисах | integration-тесты каждого сервиса |
| Работа без Redis и без identity-service | `RateLimitFailOpenTest`, `ServiceTokenInterceptorTest` |
| Полный сценарий + роли + кража токена + 429 | `scripts/e2e-smoke.sh`, в CI (GitHub Actions) |

Подробнее: [docs/testing.md](docs/testing.md).

## 🧰 Технологии

| Слой | Стек |
|---|---|
| Язык и фреймворк | Java 21 · Spring Boot 4.1.3 · Spring Web MVC · Spring WebFlux (gateway) |
| Spring Cloud и безопасность | Spring Cloud Gateway 2025.1.5 · Spring Security 7 (OAuth2 Resource Server) · Nimbus JOSE |
| Данные | PostgreSQL 17 · Spring Data JPA / Hibernate 7 · Flyway · Redis 7 |
| Тесты | JUnit 5 · Mockito · Testcontainers 2 · MockMvc · WebTestClient |
| Поставка | Docker (multi-stage, non-root) · Docker Compose · GitHub Actions |

## 📁 Структура

```
dev_lopers/
├── api-gateway/          Spring Cloud Gateway: JWT, rate limit, маршруты, единый формат ошибок
├── identity-service/     пользователи, роли, JWT, refresh-токены, JWKS
├── event-service/        ┐
├── seat-service/         │  controller · service · repository · entity · dto · mapper · client
├── booking-service/      │  Flyway-миграции в src/main/resources/db/migration
├── payment-service/      │  Dockerfile
├── ticket-service/       ┘
├── common/               общий технический код: ошибки, security, HTTP-клиенты (без бизнес-логики)
├── infra/postgres/init/  создание баз и пользователей
├── scripts/              e2e-smoke.sh · generate-jwt-key.sh
├── docs/                 архитектура · API · безопасность · тесты · ADR · примеры HTTP
├── docker-compose.yml    (+ docker-compose.jwt-key.yml — постоянный ключ JWT)
└── .github/workflows/    CI: сборка, тесты, Docker Compose, сквозной сценарий
```

## 📐 Принципы проекта

- **Своя база у каждого сервиса.** Сервисы общаются только по HTTP. Схему меняют только миграции Flyway (`ddl-auto=validate`).
- **Деньги.** Целые числа в тийинах (`priceMinor`, `amountMinor`), без `float`/`double`.
- **Время.** Всё хранится в UTC (`Instant`, `timestamptz`). На вход принимается ISO-8601 со смещением.
- **Ответы API.** Наружу отдаются только DTO. Все ошибки — Problem Details (RFC 9457) со стабильным полем `code`.
- **Конкурентность.** Решается атомарными операциями в БД, а не проверками в памяти.

## 🗺 Дорожная карта

| Этап | Содержание | Статус |
|---|---|:---:|
| 1. Audit & Stabilization | основа сервисов, модуль `common`, тест на 100 потоков, ADR | ✅ |
| 2. Security | identity-service, JWT, роли, сервисные токены, rate limiting | ✅ |
| 3. Reliability | RabbitMQ, Transactional Outbox, идемпотентные consumers, DLQ | ⏳ |
| 4. Business | организаторы и категории, поиск, «мои билеты», возврат, check-in, Payme/Click/Uzum (sandbox) | ⏳ |
| 5. Frontend | React + TypeScript + Vite, uz / ru / en | ⏳ |
| 6. Production | метрики и трассировка, backup, нагрузочные тесты | ⏳ |

Подробнее: [docs/development-plan.md](docs/development-plan.md).

## 👥 Команда Dev_lopers

| Участник | Роль |
|---|---|
| **Рахимов Шахриёр** — [@RahimovShaxriyor](https://github.com/RahimovShaxriyor) | Tech Lead |
| **Кучкаров Жахонгир** | Разработчик |

## 📚 Документация

[Архитектура](docs/architecture.md) · [API](docs/api.md) · [Безопасность](docs/security.md) ·
[Тестирование](docs/testing.md) · [План](docs/development-plan.md) · [ADR](docs/decisions/) · [HTTP-примеры](docs/http/)
