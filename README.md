# Chipta

[![CI](https://github.com/RahimovShaxriyor/dev_lopers/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/RahimovShaxriyor/dev_lopers/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/java-21-informational)
![Spring Boot 4.1](https://img.shields.io/badge/spring%20boot-4.1-informational)

Chipta — бэкенд системы продажи билетов на мероприятия, построенный на микросервисах. Он покрывает весь путь
покупателя:
- выбор места и его временное резервирование;
- оплату;
- выпуск электронного билета с QR-токеном и его проверку на входе.

Ключевые свойства системы:

- **Одно место — один покупатель.** Конкурирующие брони разрешаются атомарными операциями на уровне базы данных.
- **Идемпотентные платежи.** Повтор запроса не приводит к повторному списанию.
- **Аутентификация на JWT (RS256).** Токены проверяют и gateway, и каждый сервис. Ролевая модель USER / ORGANIZER / ADMIN.
- **Изоляция данных.** У каждого сервиса свой сервер PostgreSQL, своя база и своя учётная запись (не суперпользователь).
- **Веб-сайт.** React + TypeScript с 3D-сценой, uz / ru / en. Работает с API через тот же домен, refresh-токен
  хранится в HttpOnly cookie.

## Содержание

- [Архитектура](#архитектура)
- [Быстрый старт](#быстрый-старт)
- [Конфигурация](#конфигурация)
- [Production](#production)
- [API](#api)
- [Безопасность](#безопасность)
- [Разработка](#разработка)
- [Статус проекта](#статус-проекта)
- [Документация](#документация)

## Архитектура

```mermaid
flowchart LR
    client([Client]) --> web[web: nginx + React]
    web -->|/api| gw[api-gateway]
    gw --- redis[(Redis)]
    gw --> identity[identity-service]
    gw --> event[event-service]
    gw --> seat[seat-service]
    gw --> booking[booking-service]
    gw --> payment[payment-service]
    gw --> ticket[ticket-service]
    booking -. internal .-> seat
    booking -. internal .-> ticket
    payment -. internal .-> booking
    seat -. internal .-> event
    ticket -. internal .-> event
    identity --- iddb[(postgres-identity)]
    event --- evdb[(postgres-event)]
    seat --- stdb[(postgres-seat)]
    booking --- bkdb[(postgres-booking)]
    payment --- pmdb[(postgres-payment)]
    ticket --- tkdb[(postgres-ticket)]
```

| Сервис | Порт | Назначение |
|---|---|---|
| `web` | 3000 | Веб-сайт (React), `/api` проксируется на gateway; безопасные заголовки, CSP |
| `api-gateway` | 8080 | Единая точка входа API: проверка JWT, rate limiting, маршрутизация, единый формат ошибок |
| `identity-service` | 8086 | Учётные записи, роли, выпуск access- и refresh-токенов, JWKS, сервисные токены |
| `event-service` | 8081 | Мероприятия |
| `seat-service` | 8082 | Места, временное резервирование (hold), продажа |
| `booking-service` | 8083 | Бронирования; оркестрирует цепочку оплата → продажа места → выпуск билета |
| `payment-service` | 8084 | Платежи, идемпотентность, возвраты (сейчас — mock-провайдер) |
| `ticket-service` | 8085 | Электронные билеты и проверка QR-токена |
| `postgres-<сервис>` | — | Отдельный PostgreSQL 17 у каждого из 6 сервисов (`<сервис>_db`, владелец `<сервис>_user`); порты не публикуются |

Сервисы обмениваются данными синхронно по HTTP. Служебные эндпоинты `/internal/**`:
- требуют сервисный токен с ролью `SERVICE`;
- не публикуются через gateway.

Решения и их обоснование собраны в [Architecture Decision Records](docs/decisions/). Подробное описание
архитектуры — в [docs/architecture.md](docs/architecture.md).

**Стек:**

| Область | Технологии |
|---|---|
| Язык и фреймворк | Java 21, Spring Boot 4.1 |
| Gateway и безопасность | Spring Cloud Gateway, Spring Security (OAuth2 Resource Server) |
| Данные | Spring Data JPA, Flyway, PostgreSQL 17, Redis 7 |
| Тесты | JUnit 5, Testcontainers, Vitest, браузерный e2e в Chrome |
| Веб | React 19, TypeScript, Vite, React Three Fiber, Motion, nginx |
| Инфраструктура | Docker Compose, GitHub Actions |

## Быстрый старт

Требования: Docker с Compose v2. Для сборки вне Docker также нужен JDK 21; Maven Wrapper входит в репозиторий.

```bash
git clone git@github.com:RahimovShaxriyor/dev_lopers.git
cd dev_lopers
# .env из шаблона, все заглушки change-me заменяются случайными значениями (с ними сервисы не стартуют)
cp .env.example .env
for k in $(grep -o '^[A-Z_]*=change-me.*' .env | cut -d= -f1); do sed -i.bak "s/^$k=.*/$k=$(openssl rand -hex 24)/" .env; done; rm -f .env.bak
docker compose up -d --build --wait
```

Сайт откроется на **http://localhost:3000**, API (gateway) — на `http://localhost:8080`. При первом запуске:
- создаётся администратор из `IDENTITY_ADMIN_EMAIL` / `IDENTITY_ADMIN_PASSWORD`; при первом входе он обязан сменить
  этот пароль (`POST /api/auth/change-password`), до этого остальные вызовы получают `403 PASSWORD_CHANGE_REQUIRED`;
- в профиле `dev` загружаются демонстрационные мероприятия и места.

Проверить работу всей системы можно сквозным сценарием (нужны `curl` и `jq`):

```bash
./scripts/e2e-smoke.sh
```

Пример ручного сценария через `curl` и готовые запросы для IntelliJ / VS Code — в [docs/http/](docs/http/).
Как проверить backend руками, все скрипты проверки и что работает при отказе одного сервиса
(`./scripts/resilience-check.sh`) — в [docs/testing.md](docs/testing.md); перед релизом — [docs/release-checklist.md](docs/release-checklist.md).

## Конфигурация

Все параметры задаются в `.env`; шаблон с описанием — [.env.example](.env.example).

| Переменная | Назначение |
|---|---|
| `POSTGRES_USER`, `POSTGRES_PASSWORD` | Суперпользователь серверов PostgreSQL (init-скрипт, бэкапы; сервисы его не используют) |
| `*_DB_PASSWORD` | Пароли пользователей PostgreSQL (по одному на сервис, у каждого сервиса свой сервер) |
| `BOOKING_SERVICE_CLIENT_SECRET`, `PAYMENT_SERVICE_CLIENT_SECRET`, `SEAT_SERVICE_CLIENT_SECRET`, `TICKET_SERVICE_CLIENT_SECRET` | Учётные данные сервисов для межсервисных вызовов (32+ символа, не `change-me`, иначе сервис не стартует) |
| `QR_TOKEN_SECRET` | Ключ QR-токенов билетов (HMAC, 32+ символа); смена ключа делает все выданные QR недействительными |
| `IDENTITY_ADMIN_EMAIL`, `IDENTITY_ADMIN_PASSWORD` | Первый администратор (пароль: политика паролей, не частый, не `change-me`; сменить при первом входе) |
| `SPRING_PROFILES_ACTIVE` | `dev` — демо-данные (афиша из 30 событий — 29 опубликованных и 1 черновик, пометка `demo`; пересоздаётся при каждом старте: даты сдвигаются на период от следующей недели до ~9 недель вперёд, правки демо-событий сбрасываются, отменённые остаются отменёнными); `prod` — production-настройки и проверки (см. «Production») |
| `CHIPTA_DOMAIN`, `CADDY_HTTP_PORT`, `CADDY_HTTPS_PORT` | Домен и порты HTTPS (только профиль compose `tls`) |
| `WEB_HOST_PORT` | Порт веб-сайта (по умолчанию 3000) |
| `GATEWAY_HOST_PORT` | Порт gateway на хосте (по умолчанию 8080, только `127.0.0.1`) |
| `BOOKING_HOLD_DURATION` | Сколько неоплаченная бронь удерживает место (по умолчанию `PT10M`) |
| `RATE_LIMIT_*` | Лимиты запросов в gateway |

**Ключ подписи токенов.** По умолчанию identity-service при каждом запуске создаёт временный ключ подписи.
Для постоянного ключа выполните:

```bash
./scripts/generate-jwt-key.sh
docker compose -f docker-compose.yml -f docker-compose.jwt-key.yml up -d
```

**Базы данных.** У каждого сервиса свой сервер PostgreSQL (`postgres-event` … `postgres-identity`), порты наружу не
открыты; консоль: `docker compose exec postgres-event psql -U event_user event_db`. Порты `127.0.0.1:5441–5446`
(event, seat, booking, payment, ticket, identity) — по желанию: `docker compose -f docker-compose.yml -f docker-compose.db-ports.yml up -d`.

```bash
./scripts/backup-db.sh                  # все 6 баз -> backups/<сервис>/<сервис>_db-<UTC>.dump, хранятся 7 последних (KEEP=N)
./scripts/backup-db.sh payment          # одна база
./scripts/restore-db.sh payment backups/payment/payment_db-<UTC>.dump   # сначала во временную базу, затем подмена (сервис стоит секунды)
```

Переход со старой схемы (один сервер `postgres` на все базы, до ветки `feat/db-per-service`):
`./scripts/migrate-to-db-per-service.sh` — останавливает сервисы, переносит каждую базу (pg_dump/pg_restore, владелец
`<сервис>_user`), сравнивает число строк в каждой таблице, затем `docker compose up -d --build --wait`. Старый volume
не удаляется (сервис `postgres` остаётся в профиле compose `legacy`); команды удаления скрипт печатает в конце.
Пока в старом volume есть данные, а миграция не завершена (скрипт после сверки строк ставит метку
`.migrated-from-legacy` в каждый новый volume), `docker compose up` не запустит систему: одноразовая проверка
`db-upgrade-check` завершается ошибкой с подсказкой (иначе сервисы молча стартовали бы на пустых базах).

## Production

**Профиль `prod`** (`SPRING_PROFILES_ACTIVE=prod` в `.env`, применяется ко всем Java-сервисам):
- сервис не стартует без постоянного ключа подписи (`JWT_PRIVATE_KEY_FILE`), вместе с профилем `dev`, с демо-данными
  (`db/seed`) и с пустым или `change-me` паролем БД — в логе блок `APPLICATION FAILED TO START` с причиной;
- Swagger UI и `/v3/api-docs` выключены;
- логи — одна JSON-строка на событие (Elastic Common Schema) с `traceId`/`spanId`.

Секреты проверяются в любом профиле: секрет сервиса и `QR_TOKEN_SECRET` — не короче 32 символов и не `change-me`,
пароль администратора — по политике паролей (перед его созданием).

**HTTPS (Caddy).** Профиль compose `tls` добавляет Caddy перед сайтом: сертификат Let's Encrypt для `CHIPTA_DOMAIN`
выпускается автоматически, HTTP перенаправляется на HTTPS, ответы получают `Strict-Transport-Security`.
DNS домена должен указывать на сервер, порты 80 и 443 — открыты.

```bash
# в .env: CHIPTA_DOMAIN=chipta.example.uz, SPRING_PROFILES_ACTIVE=prod
./scripts/generate-jwt-key.sh
docker compose -f docker-compose.yml -f docker-compose.jwt-key.yml --profile tls up -d --build --wait
```

Без `--profile tls` всё работает как раньше: HTTP на порту 3000. Настройки Caddy — [infra/caddy/Caddyfile](infra/caddy/Caddyfile).

**Ресурсы.** У каждого контейнера `mem_limit` и `cpus` (Java-сервисы: 512 МБ, heap — 75 %), логи Docker
ротируются: 3 файла по 10 МБ. Gateway при старте ждёт только identity-service и Redis.

**Наблюдаемость.**
- Метрики Prometheus: `/actuator/prometheus` на порту `9091` каждого Java-сервиса. Порт не публикуется и не
  проксируется gateway/nginx — метрики доступны только внутри сети compose, например
  `docker compose exec api-gateway wget -qO- localhost:9091/actuator/prometheus`.
  Свои счётчики для алертов: `payments_needs_attention_total`, `bookings_refund_needs_attention_total`,
  `auth_login_failed_total{reason}`, `auth_login_locked_total`, `auth_refresh_token_reuse_total`.
- Трассировка (Micrometer Tracing + OpenTelemetry): каждый запрос получает `traceId`, gateway и HTTP-клиенты сервисов
  передают его дальше (`traceparent`), поэтому одна бронь видна в логах всех сервисов с одним `traceId`.
  Спаны пока никуда не экспортируются (нет Jaeger/Tempo).
- `X-Request-Id`: gateway принимает его от клиента (или создаёт) и возвращает в ответе, в том числе на свои ошибки.
  Ответы 5xx сервисов содержат `traceId`.

Чеклист перед запуском — [docs/security.md](docs/security.md#production-чеклист).

## API

Все внешние запросы идут через gateway с префиксом `/api`. Без токена доступны вход, регистрация и чтение
мероприятий и мест; остальным запросам нужен заголовок `Authorization: Bearer <access token>`.

| Ресурс | Основные операции |
|---|---|
| `/api/auth` | `register`, `login`, `refresh`, `logout` |
| `/api/users` | профиль текущего пользователя, назначение ролей (ADMIN) |
| `/api/events` | список и просмотр (черновики — только владелец и ADMIN); создание (ORGANIZER, ADMIN), изменение — владелец или ADMIN |
| `/api/seats` | доступность мест; создание (владелец мероприятия или ADMIN) |
| `/api/bookings` | создание, просмотр и отмена собственных бронирований |
| `/api/payments` | оплата бронирования (заголовок `Idempotency-Key`) |
| `/api/tickets` | собственные билеты; проверка QR-токена (организатор этого мероприятия или ADMIN) |

Правила API:
- Ошибки возвращаются в формате [RFC 9457 Problem Details](https://www.rfc-editor.org/rfc/rfc9457) со
  стабильным машиночитаемым полем `code`.
- Денежные суммы передаются целыми числами в минимальных единицах (тийинах).
- Время передаётся в UTC в формате ISO-8601.

Интерактивная документация всех сервисов собрана в одном Swagger UI на gateway:
**http://localhost:8080/swagger-ui.html**. Сервис выбирается в списке «Select a definition». Чтобы вызывать
защищённые методы, получите токен через `POST /api/auth/login` и вставьте его в «Authorize».

Полное описание с примерами запросов и ответов — в [docs/api.md](docs/api.md).

## Безопасность

- **Access-токены.** JWT, подпись RS256, время жизни 15 минут. Проверяются подпись, `exp`, `iss` и `aud`.
  Публичные ключи публикуются через JWKS.
- **Refresh-токены.** Ротируются при каждом использовании. Повторное предъявление старого токена отзывает всю сессию.
- **Пользователь.** Определяется только по проверенному токену; заголовки идентификации от клиента игнорируются.
- **Межсервисные вызовы.** Авторизуются отдельными сервисными токенами (client credentials).
- **Rate limiting.** Работает в Redis: по IP-адресу и по пользователю, с отдельным строгим лимитом на вход.
  `X-Forwarded-For` принимается только от nginx сайта и Caddy.
- **Первый администратор** обязан сменить пароль из `.env` при первом входе.

Модель угроз, управление секретами и чеклист для production — в [docs/security.md](docs/security.md).

## Разработка

```bash
./mvnw clean verify                  # сборка, unit- и integration-тесты (требуется Docker для Testcontainers)
./mvnw -pl booking-service -am verify  # один модуль
```

Integration-тесты запускаются на реальных PostgreSQL и Redis в Testcontainers. Отдельно покрыты:
- конкурентные сценарии: 100 параллельных броней одного места, параллельные refresh и платежи с одним ключом;
- сценарии отказа: недоступный Redis, недоступный identity-service.

Подробнее — [docs/testing.md](docs/testing.md).

Структура репозитория:

```
frontend/            веб-сайт: React + TypeScript + Vite, nginx (см. frontend/README.md)
api-gateway/         Spring Cloud Gateway
identity-service/    учётные записи и токены
event-service/       мероприятия
seat-service/        места
booking-service/     бронирования
payment-service/     платежи
ticket-service/      билеты
common/              общий технический код сервисов (обработка ошибок, безопасность, HTTP-клиенты)
infra/               инициализация PostgreSQL, Caddyfile (HTTPS)
scripts/             сквозной тест, генерация ключа подписи, бэкап/восстановление и миграция баз
docs/                архитектура, API, безопасность, тестирование, ADR
```

Соглашения:
- Каждый сервис владеет своей схемой и меняет её только миграциями Flyway.
- Наружу отдаются только DTO.
- Бизнес-ошибки имеют стабильные коды.

CI (GitHub Actions) на каждый push и pull request выполняет сборку, все тесты (с порогом покрытия JaCoCo:
отчёт — `*/target/site/jacoco/index.html`), `npm audit` и сквозной сценарий в Docker Compose. Dependabot раз в неделю
предлагает обновления Maven, npm, базовых образов и GitHub Actions.

## Статус проекта

Проект в активной разработке. Работа идёт по [плану](docs/development-plan.md).

Реализовано:
- основной сценарий бронирования, оплаты и выпуска билетов;
- аутентификация и авторизация;
- rate limiting;
- веб-сайт с полным путём покупки (регистрация → места → бронь → тестовая оплата → билет с QR-кодом).

Следующие этапы:

| Этап | Содержание |
|---|---|
| Надёжность | Асинхронные события через RabbitMQ и Transactional Outbox |
| Бизнес-функции | Каталог и поиск, возвраты, check-in, интеграция с платёжными провайдерами |
| Веб-клиент | «мои брони и билеты», категории и фото мероприятий (после доработки API) |
| Эксплуатация | Prometheus/Grafana и экспорт трасс, резервное копирование, нагрузочное тестирование |

## Документация

| Документ | Содержание |
|---|---|
| [docs/architecture.md](docs/architecture.md) | Архитектура и ключевые решения |
| [docs/api.md](docs/api.md) | Справочник API |
| [docs/security.md](docs/security.md) | Безопасность |
| [docs/testing.md](docs/testing.md) | Запуск с нуля, ручная проверка backend, скрипты проверки, отказоустойчивость, автотесты |
| [docs/release-checklist.md](docs/release-checklist.md) | Чеклист релиза и известные ограничения |
| [docs/resilience-report.md](docs/resilience-report.md) | Последний отчёт `scripts/resilience-check.sh` |
| [docs/decisions/](docs/decisions/) | Architecture Decision Records |
| [docs/development-plan.md](docs/development-plan.md) | План развития |

## Команда

Разрабатывается командой Dev_lopers:
- Рахимов Шахриёр ([@RahimovShaxriyor](https://github.com/RahimovShaxriyor)) — Tech Lead;
- Кучкаров Жахонгир.
