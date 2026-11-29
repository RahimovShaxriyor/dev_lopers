<div align="center">

# chipta.

**Билеты на вечеринки, концерты и фестивали Ташкента.**
Микросервисная платформа: от выбора места до QR-билета на входе.

[![CI](https://github.com/RahimovShaxriyor/dev_lopers/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/RahimovShaxriyor/dev_lopers/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 4.1](https://img.shields.io/badge/Spring%20Boot-4.1-6DB33F)
![React 19](https://img.shields.io/badge/React-19-61DAFB)
![PostgreSQL 17](https://img.shields.io/badge/PostgreSQL-17-336791)
![Docker Compose](https://img.shields.io/badge/Docker-Compose-2496ED)

<img src="docs/images/hero.webp" alt="Главная страница Chipta: 3D-сцена клубной ночи" width="100%">

</div>

## Содержание

- [Что умеет](#что-умеет)
- [Скриншоты](#скриншоты)
- [Архитектура](#архитектура)
- [Быстрый старт](#быстрый-старт)
- [Как проверить](#как-проверить)
- [Отказоустойчивость](#отказоустойчивость)
- [API](#api)
- [Безопасность](#безопасность)
- [Надёжность платежей](#надёжность-платежей)
- [Конфигурация](#конфигурация)
- [Production](#production)
- [Разработка](#разработка)
- [Документация](#документация)
- [Ограничения и планы](#ограничения-и-планы)
- [Команда](#команда)

## Что умеет

**Для посетителя**
- Афиша с фото, жанрами, ценой «от …» и бейджами «18+», «Мало мест», «Распродано».
- Выбор мест на схеме зала, удержание места на время оплаты с таймером.
- Оплата (сейчас тестовый провайдер), электронный билет с QR-кодом.
- Личный кабинет: мои билеты и брони, возврат денег до начала мероприятия, смена пароля.
- Сайт на трёх языках (uz / ru / en), 3D-сцена клубной ночи на главной, облегчённый режим для телефонов.

**Для организатора**
- Создание мероприятий и схемы зала, публикация, отмена с автоматическим возвратом всем покупателям.
- Проверка QR на входе: билет пропускает только один раз и только на своё мероприятие.

**Для платформы**
- Роли USER / ORGANIZER / ADMIN, блокировка пользователей, журнал действий администраторов.
- Отдельный сервер PostgreSQL у каждого сервиса, бэкапы и восстановление одной базы.
- Отказ одного сервиса не роняет остальные: проверяется скриптом, отчёт в репозитории.

## Скриншоты

| Афиша | Страница мероприятия |
|---|---|
| <img src="docs/images/afisha.webp" alt="Афиша с карточками мероприятий"> | <img src="docs/images/event.webp" alt="Страница мероприятия"> |

| Личный кабинет | Телефон |
|---|---|
| <img src="docs/images/account.webp" alt="Мои билеты и брони"> | <img src="docs/images/phone.webp" alt="Афиша на телефоне" width="260"> |

## Архитектура

```mermaid
flowchart LR
    client([Браузер]) --> web[web: nginx + React]
    web -->|/api| gw[api-gateway]
    gw --- redis[(Redis)]
    gw --> identity[identity]
    gw --> event[event]
    gw --> seat[seat]
    gw --> booking[booking]
    gw --> payment[payment]
    gw --> ticket[ticket]
    payment -. confirm .-> booking
    booking -. hold / sell .-> seat
    booking -. issue .-> ticket
    seat -. status .-> event
    ticket -. organizer .-> event
    identity --- iddb[(postgres-identity)]
    event --- evdb[(postgres-event)]
    seat --- stdb[(postgres-seat)]
    booking --- bkdb[(postgres-booking)]
    payment --- pmdb[(postgres-payment)]
    ticket --- tkdb[(postgres-ticket)]
```

| Сервис | Порт | Отвечает за |
|---|---|---|
| `web` | 3000 | Сайт (React), прокси `/api` на gateway, CSP и заголовки безопасности |
| `api-gateway` | 8080 | Единая точка входа: проверка JWT, rate limiting, маршрутизация, единый формат ошибок |
| `identity-service` | 8086 | Аккаунты, роли, блокировка, access- и refresh-токены, JWKS, сервисные токены, журнал действий |
| `event-service` | 8081 | Мероприятия, владелец, статусы и переходы между ними, фильтры афиши |
| `seat-service` | 8082 | Места, удержание (hold), продажа, сводка цен и свободных мест |
| `booking-service` | 8083 | Брони, лимит мест на пользователя, возвраты, отмена мероприятий |
| `payment-service` | 8084 | Платежи, идемпотентность, сверка и возвраты (mock-провайдер) |
| `ticket-service` | 8085 | Билеты, QR-токены, однократная проверка на входе |
| `postgres-<сервис>` | — | Свой PostgreSQL 17 у каждого из 6 сервисов, роль без прав суперпользователя |

Как устроено:
- **Синхронный HTTP.** Цепочку «оплата → продажа места → выпуск билета» ведёт payment-service. Сбои добиваются фоновыми задачами с повторами ([ADR 0001](docs/decisions/0001-booking-orchestrator-sync-rest.md), [ADR 0010](docs/decisions/0010-payment-reliability.md)).
- **Служебные `/internal/**`.** Нужен сервисный токен, и каждый эндпоинт принимает только свои сервисы-клиенты. Через gateway эти эндпоинты не публикуются.
- **Одно место — один покупатель.** Атомарные условные `UPDATE` и уникальные индексы ([ADR 0002](docs/decisions/0002-atomic-conditional-update.md)).
- **Деньги и время.** Деньги — целые числа в тийинах ([ADR 0003](docs/decisions/0003-money-as-long-minor-units.md)), время — UTC.

| Область | Технологии |
|---|---|
| Бэкенд | Java 21, Spring Boot 4.1, Spring Cloud Gateway, Spring Security (OAuth2 Resource Server) |
| Данные | Spring Data JPA, Flyway, PostgreSQL 17, Redis 7 |
| Веб | React 19, TypeScript, Vite, React Three Fiber, Motion, nginx |
| Наблюдаемость | Micrometer, Prometheus, OpenTelemetry (traceId), структурированные логи |
| Тесты | JUnit 5, Testcontainers, Vitest, Testing Library, e2e в Chrome |
| Инфраструктура | Docker Compose, Caddy (HTTPS), GitHub Actions, Dependabot |

## Быстрый старт

Нужен Docker с Compose v2. Для сборки без Docker — ещё JDK 21, Maven Wrapper уже в репозитории.

```bash
git clone git@github.com:RahimovShaxriyor/dev_lopers.git
cd dev_lopers

# .env из шаблона: все заглушки change-me заменяются случайными значениями (с заглушками сервисы не стартуют)
cp .env.example .env
for k in $(grep -o '^[A-Z_]*=change-me.*' .env | cut -d= -f1); do
  sed -i.bak "s/^$k=.*/$k=$(openssl rand -hex 24)/" .env
done; rm -f .env.bak

docker compose up -d --build --wait
```

| Что | Где |
|---|---|
| Сайт | http://localhost:3000 |
| API (gateway) | http://localhost:8080 (порт задаёт `GATEWAY_HOST_PORT`) |
| Swagger UI всех сервисов | http://localhost:8080/swagger-ui.html |

При первом запуске:
- **Администратор** создаётся из `IDENTITY_ADMIN_EMAIL` / `IDENTITY_ADMIN_PASSWORD`. При первом входе он обязан сменить пароль, до этого API отвечает `403 PASSWORD_CHANGE_REQUIRED`.
- **Демо-афиша** (профиль `dev`): 30 мероприятий на реальных площадках Ташкента с фото и тарифами. Даты считаются от текущего дня.
- **Тестовая оплата:** карта `tok_fail` отклоняется, любая другая проходит.

## Как проверить

```bash
./scripts/e2e-smoke.sh                        # сквозной сценарий API: регистрация → бронь → оплата → билет → QR → возврат → отмена
cd frontend && node scripts/e2e.mjs http://localhost:3000   # тот же путь в браузере
./scripts/resilience-check.sh                 # по очереди выключает каждый компонент и проверяет, что работает
```

Пошаговая ручная проверка бэкенда (Swagger, curl, тестовые карты, логи, метрики) описана в [docs/testing.md](docs/testing.md). Готовые запросы для IntelliJ и VS Code лежат в [docs/http/](docs/http/).

## Отказоустойчивость

`./scripts/resilience-check.sh` по очереди останавливает каждый из 14 компонентов и прогоняет 13 сценариев, затем включает компонент обратно. Если прервать скрипт, весь стек всё равно поднимается обратно. Сводка последнего прогона ([полный отчёт](docs/resilience-report.md)):

| Выключен | Перестаёт работать (остальное работает) | Поднимается за |
|---|---|---|
| identity / его БД | вход, обновление токена, профиль. Уже вошедшие пользователи продолжают покупать | 18 с / 7 с |
| event / его БД | афиша, места, бронь, оплата | 18 с / 8 с |
| seat / его БД | места, бронь, оплата | 18 с / 7 с |
| booking / его БД | бронь, оплата | 19 с / 9 с |
| payment / его БД | только оплата | 19 с / 8 с |
| ticket / его БД | мои билеты, проверка QR. Оплата проходит, билет выпускается автоматически после включения | 19 с / 7 с |
| redis | ничего (лимиты запросов работают в режиме fail-open, для входа есть локальный лимит) | 9 с |
| web | сайт. API на gateway работает | 12 с |

Вместо зависаний клиент получает быстрый ответ `503` в формате Problem Details. Если оплата получила `503` из-за отказа event, seat, booking или payment, деньги не списаны, и бронь можно оплатить снова. Если отказал ticket, деньги уже списаны, а билет выпускается автоматически после восстановления.

## API

Внешние запросы идут через gateway с префиксом `/api`. Без токена доступны вход, регистрация, афиша и места. Остальным запросам нужен `Authorization: Bearer <access token>`.

| Ресурс | Основное |
|---|---|
| `/api/auth` | `register`, `login`, `refresh`, `logout`, `change-password` |
| `/api/users` | профиль, роли, блокировка и разблокировка (ADMIN) |
| `/api/admin/audit` | журнал действий (ADMIN) |
| `/api/events` | афиша с фильтрами (`category`, `from`/`to`, `city`, `q`, `upcoming`), создание и изменение (владелец или ADMIN) |
| `/api/seats` | места и доступность, сводка `summary?eventIds=` (цена «от», свободные места), создание мест |
| `/api/bookings` | бронь, мои брони, отмена, возврат денег |
| `/api/payments` | оплата с заголовком `Idempotency-Key`, мои платежи |
| `/api/tickets` | мои билеты, проверка QR (организатор мероприятия или ADMIN) |

Правила:
- **Ошибки** приходят в формате [RFC 9457 Problem Details](https://www.rfc-editor.org/rfc/rfc9457) со стабильным полем `code`, например `SEAT_NOT_AVAILABLE` или `TICKET_ALREADY_USED`.
- **Списки** возвращаются постранично, `size` не больше 100.
- **Деньги** передаются в тийинах (`long`), **время** — в UTC, ISO-8601.

Полный справочник с примерами: [docs/api.md](docs/api.md).

## Безопасность

- **JWT RS256.** Access-токен живёт 15 минут. Подпись, `exp`, `iss` и `aud` проверяют и gateway, и каждый сервис. Ключи публикуются через JWKS, а при недоступности identity они держатся в кэше до 30 минут.
- **Refresh-токены.** HttpOnly cookie, ротация при каждом использовании, отзыв всей сессии при повторном использовании старого токена. Сессия живёт не дольше 90 дней.
- **Вход.** BCrypt, отказ в 2100 самых частых паролях, блокировка на 15 минут после 5 неудачных попыток. Ответ одинаковый для существующего и несуществующего email.
- **QR-билеты.** Токен — HMAC от id билета, в базе хранится только SHA-256. Проверка однократная: повторное сканирование возвращает `TICKET_ALREADY_USED`.
- **Межсервисные вызовы.** Отдельные сервисные токены, список разрешённых клиентов на каждый внутренний эндпоинт.
- **Изоляция данных.** Отдельный сервер БД на сервис, роли без прав суперпользователя, порты баз наружу закрыты.
- **Секреты.** Сервис не стартует с короткими секретами или с `change-me`. Первый администратор обязан сменить пароль.

Модель угроз и чеклист: [docs/security.md](docs/security.md).

## Надёжность платежей

- **Двухфазная оплата.** Сначала бронь закрепляется за платежом и продлевает удержание места, потом списываются деньги. Медленная оплата (3DS) не заканчивается списанием, за которым идёт возврат.
- **Без вечного PENDING.** Если провайдер не ответил, платёж сверяется по ключу идемпотентности. Деньги, пришедшие после отмены, автоматически возвращаются.
- **Возвраты.** Статус `REFUND_PENDING` держится, пока провайдер не подтвердит возврат. Неудачные возвраты повторяются.
- **Повторы с паузой.** Пауза удваивается, после исчерпания попыток ставится флаг `needs_attention` для ручного разбора, есть метрика.
- **Отмена мероприятия.** Все брони отменяются, оплаченные возвращаются на 100%, билеты аннулируются.

Подробности: [ADR 0010](docs/decisions/0010-payment-reliability.md), [ADR 0011](docs/decisions/0011-refunds-and-event-cancellation.md).

## Конфигурация

Все параметры задаются в `.env`, шаблон с описанием — [.env.example](.env.example).

| Переменная | Назначение |
|---|---|
| `POSTGRES_USER`, `POSTGRES_PASSWORD` | Суперпользователь серверов БД (только init и бэкапы, сервисы его не используют) |
| `*_DB_PASSWORD` | Пароль роли каждого сервиса в его базе |
| `*_SERVICE_CLIENT_SECRET` | Секреты для межсервисных вызовов: не меньше 32 символов |
| `QR_TOKEN_SECRET` | Ключ QR-токенов: не меньше 32 символов. После смены все выданные QR перестают работать |
| `IDENTITY_ADMIN_EMAIL`, `IDENTITY_ADMIN_PASSWORD` | Первый администратор |
| `SPRING_PROFILES_ACTIVE` | `dev` — демо-данные, `prod` — production-проверки |
| `WEB_HOST_PORT`, `GATEWAY_HOST_PORT` | Порты сайта и gateway на хосте |
| `BOOKING_HOLD_DURATION` | Сколько неоплаченная бронь держит место (по умолчанию `PT10M`) |
| `CHIPTA_DOMAIN` | Домен для HTTPS (профиль `tls`) |

**Базы данных:**

```bash
./scripts/backup-db.sh                    # все 6 баз -> backups/<сервис>/, хранятся 7 последних
./scripts/backup-db.sh payment            # одна база
./scripts/restore-db.sh payment backups/payment/<файл>.dump   # сначала во временную базу, затем подмена
docker compose exec postgres-event psql -U event_user event_db # консоль
```

Если вы переходите со старой схемы с одним общим сервером, запустите `./scripts/migrate-to-db-per-service.sh`. Он переносит каждую базу и сверяет число строк. Пока перенос не завершён, `docker compose up` не запустит сервисы на пустых базах.

## Production

```bash
# в .env: SPRING_PROFILES_ACTIVE=prod, CHIPTA_DOMAIN=chipta.example.uz
./scripts/generate-jwt-key.sh
docker compose -f docker-compose.yml -f docker-compose.jwt-key.yml --profile tls up -d --build --wait
```

- **Профиль `prod`.** Сервис не стартует без постоянного JWT-ключа, с демо-данными или со слабыми паролями. Swagger выключен, логи в JSON с `traceId`.
- **HTTPS.** Caddy в профиле `tls`: сертификат Let's Encrypt, редирект на HTTPS, HSTS.
- **Ресурсы.** Лимиты памяти и CPU у каждого контейнера, ротация логов.
- **Метрики.** `/actuator/prometheus` на внутреннем порту 9091 каждого сервиса, есть свои счётчики для алертов. Каждому запросу присваиваются `X-Request-Id` и сквозной `traceId`.

Перед запуском: [docs/release-checklist.md](docs/release-checklist.md).

## Разработка

```bash
./mvnw clean verify                      # все модули: unit- и integration-тесты (Testcontainers, нужен Docker)
./mvnw -pl booking-service -am verify    # один модуль
cd frontend && npm ci && npm run build && npm run lint && npm run test
```

```
api-gateway/         Spring Cloud Gateway
identity-service/    аккаунты, токены, роли, журнал действий
event-service/       мероприятия
seat-service/        места
booking-service/     брони, возвраты, отмена мероприятий
payment-service/     платежи
ticket-service/      билеты и QR
common/              общий код: ошибки, безопасность, HTTP-клиенты, проверки конфигурации
frontend/            сайт: React + TypeScript + Vite, nginx
infra/               инициализация PostgreSQL, Caddyfile
scripts/             e2e, отказоустойчивость, бэкапы, миграция баз, ключ JWT
docs/                архитектура, API, безопасность, тестирование, ADR
```

Соглашения:
- **Схема БД.** Каждый сервис владеет своей схемой и меняет её только миграциями Flyway.
- **Ответы API.** Наружу отдаются только DTO, бизнес-ошибки имеют стабильные коды.

**CI** (GitHub Actions) на каждый push и pull request: сборка, все тесты с порогом покрытия JaCoCo, `npm audit` и сквозной сценарий в Docker Compose. **Dependabot** раз в неделю обновляет Maven, npm, образы и GitHub Actions.

## Документация

| Документ | О чём |
|---|---|
| [docs/architecture.md](docs/architecture.md) | Архитектура и потоки данных |
| [docs/api.md](docs/api.md) | Справочник API |
| [docs/security.md](docs/security.md) | Безопасность, модель угроз |
| [docs/testing.md](docs/testing.md) | Запуск с нуля, ручная проверка, автотесты |
| [docs/resilience-report.md](docs/resilience-report.md) | Отчёт проверки отказоустойчивости |
| [docs/release-checklist.md](docs/release-checklist.md) | Чеклист релиза и известные ограничения |
| [docs/decisions/](docs/decisions/) | Architecture Decision Records (12 решений) |
| [frontend/README.md](frontend/README.md) | Сайт: структура, 3D-сцена, фото |

## Ограничения и планы

Сейчас:
- **Оплата.** Платёжный провайдер тестовый (mock).
- **Почта.** Нет подтверждения email и восстановления пароля, для них нужен SMTP.
- **Демо-данные.** Используют имена реальных артистов и только для локальной разработки. Перед публичным запуском их нужно заменить.
- **Простой identity.** Если сервис входа лежит дольше 4 минут, места, брони и оплата отвечают `503`: истекают сервисные токены.

Следующие шаги:

| Направление | Что |
|---|---|
| Админка | Дашборд продаж, управление мероприятиями и залом, брони и возвраты, пользователи, сканер QR с камеры |
| Афиша | Блок «Главное на неделе», фильтры по дате и жанру в интерфейсе, тарифы и карта на странице мероприятия |
| Платформа | Реальный платёжный провайдер, SMTP, события через брокер сообщений (Outbox) |
| Эксплуатация | Grafana и экспорт трасс, нагрузочное тестирование |

## Команда

Разрабатывается командой **Dev_lopers**:
- Рахимов Шахриёр ([@RahimovShaxriyor](https://github.com/RahimovShaxriyor)) — Tech Lead
- Кучкаров Жахонгир

Фото мероприятий взяты с [Unsplash](https://unsplash.com) по Unsplash License, авторы перечислены в [frontend/public/images/events/CREDITS.md](frontend/public/images/events/CREDITS.md).
