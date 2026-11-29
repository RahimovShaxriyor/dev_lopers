# Тестирование

Первая часть — для владельца: как поднять систему с нуля и проверить backend руками и скриптами.
Вторая — автотесты для разработчиков. Перед релизом — [release-checklist.md](release-checklist.md).

## 1. Запуск с нуля

Нужны Docker (Compose v2), `curl`, `jq` (или `python3`), `openssl`. Для сборки вне Docker — JDK 21, для сайта — Node 22.

```bash
cp .env.example .env
# все заглушки change-me... -> случайные значения (с заглушками сервисы не стартуют)
for k in $(grep -o '^[A-Z_]*=change-me.*' .env | cut -d= -f1); do sed -i.bak "s/^$k=.*/$k=$(openssl rand -hex 24)/" .env; done; rm -f .env.bak
# в .env задать свои IDENTITY_ADMIN_EMAIL и IDENTITY_ADMIN_PASSWORD (8+ символов, не частый пароль)
./scripts/generate-jwt-key.sh                 # постоянный ключ подписи: сессии переживают рестарт identity
docker compose -f docker-compose.yml -f docker-compose.jwt-key.yml up -d --build --wait
docker compose ps                             # все контейнеры (healthy)
```

Без `generate-jwt-key.sh` и второго `-f` тоже работает (`docker compose up -d --build --wait`), но тогда ключ
временный: каждый рестарт identity-service выходит из всех сессий. Адреса: сайт **http://localhost:3000**, API
(gateway) — `http://localhost:$GATEWAY_HOST_PORT` (по умолчанию 8080, у нас в `.env` — 8090, только с этой машины).

**Первый вход администратора.** Откройте сайт → «Войти» → e-mail и пароль из `.env`. Система сразу требует сменить
пароль (`/change-password`); до смены все вызовы, кроме `GET /api/users/me` и `POST /api/auth/change-password`,
отвечают `403 PASSWORD_CHANGE_REQUIRED`. После смены пароль из `.env` больше не действует — для скриптов
(`e2e-smoke.sh`, `resilience-check.sh`, `cleanup-test-events.sh`) передайте новый: `ADMIN_PASSWORD='<новый>' ./scripts/...`
или впишите его в `IDENTITY_ADMIN_PASSWORD` в `.env` (на запуск сервисов это уже не влияет).

## 2. Ручная проверка backend

Во всех примерах ниже порт gateway — 8090, как в нашем `.env`; с `.env` по умолчанию подставьте 8080.

**Swagger:** http://localhost:8090/swagger-ui.html (только профиль `dev`). Сверху выбирается сервис. Получите токен
`POST /api/auth/login` (identity-service), нажмите **Authorize** и вставьте `accessToken` — дальше запросы идут с ним.

**Готовые запросы:** [docs/http/ticket-booking-flow.http](http/ticket-booking-flow.http) и
[errors-and-edge-cases.http](http/errors-and-edge-cases.http) — для IntelliJ IDEA / VS Code REST Client, выполнять
сверху вниз (см. [docs/http/README.md](http/README.md)).

**Основной сценарий через curl** (организатор — пользователь, которому администратор выдал роль `ORGANIZER`):

```bash
GW=http://localhost:8090; ID=$RANDOM
j() { curl -s -H 'Content-Type: application/json' "$@"; }
# регистрация и вход покупателя и организатора
j -X POST $GW/api/auth/register -d "{\"email\":\"buyer$ID@example.com\",\"password\":\"buyer-pass-1\"}"
ORG_ID=$(j -X POST $GW/api/auth/register -d "{\"email\":\"org$ID@example.com\",\"password\":\"org-pass-12\"}" | jq -r .id)
ADMIN=$(j -X POST $GW/api/auth/login -d '{"email":"<IDENTITY_ADMIN_EMAIL из .env>","password":"<текущий пароль админа>"}' | jq -r .accessToken)
j -X PUT $GW/api/users/$ORG_ID/roles -H "Authorization: Bearer $ADMIN" -d '{"roles":["ORGANIZER"]}'
ORG=$(j -X POST $GW/api/auth/login -d "{\"email\":\"org$ID@example.com\",\"password\":\"org-pass-12\"}" | jq -r .accessToken)
LOGIN=$(j -X POST $GW/api/auth/login -d "{\"email\":\"buyer$ID@example.com\",\"password\":\"buyer-pass-1\"}")
TOKEN=$(jq -r .accessToken <<<"$LOGIN")
# refresh: новая пара токенов (старый refresh больше не действует)
j -X POST $GW/api/auth/refresh -d "{\"refreshToken\":\"$(jq -r .refreshToken <<<"$LOGIN")\"}" | jq '{expiresIn}'
# организатор создаёт событие и места (цены в тийинах: 15000000 = 150 000 сум)
EVENT=$(j -X POST $GW/api/events -H "Authorization: Bearer $ORG" -d '{"title":"Manual Test","venue":"Tashkent",
  "startsAt":"2027-06-01T19:00:00Z","status":"PUBLISHED"}' | jq -r .id)
SEAT=$(j -X POST $GW/api/seats -H "Authorization: Bearer $ORG" -d "{\"eventId\":$EVENT,
  \"seats\":[{\"rowLabel\":\"A\",\"seatNumber\":1,\"priceMinor\":15000000}]}" | jq -r '.[0].id')
j "$GW/api/events?page=0&size=5" | jq '.items[].title'               # афиша (без токена)
j "$GW/api/seats?eventId=$EVENT&availableOnly=true" | jq length        # свободные места
# бронь -> оплата -> билет
BOOKING=$(j -X POST $GW/api/bookings -H "Authorization: Bearer $TOKEN" -d "{\"seatId\":$SEAT}" | jq -r .id)
j -X POST $GW/api/payments -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: pay-$BOOKING" \
  -d "{\"bookingId\":$BOOKING,\"cardToken\":\"tok_success\"}" | jq '{status, bookingConfirmed}'
TICKET=$(j $GW/api/bookings/$BOOKING -H "Authorization: Bearer $TOKEN" | jq -r .ticketId)
QR=$(j $GW/api/tickets/$TICKET -H "Authorization: Bearer $TOKEN" | jq -r .qrToken)
# проверка QR на входе (организатор): первый раз valid=true, второй — TICKET_ALREADY_USED
j -X POST $GW/api/tickets/validate -H "Authorization: Bearer $ORG" -d "{\"qrToken\":\"$QR\",\"eventId\":$EVENT}" | jq
# возврат (только для неиспользованного билета: оформите вторую бронь и оплату и верните её)
# j -X POST $GW/api/bookings/<id>/refund -H "Authorization: Bearer $TOKEN" | jq .status   # REFUNDED
# в конце отменить событие: PUT /api/events/$EVENT с тем же телом и "status":"CANCELLED"
```

**Тестовые карты** (платёжный провайдер — mock): `tok_success` — оплата проходит; `tok_fail` — отказ
`CARD_DECLINED`, бронь остаётся неоплаченной и её можно оплатить снова. Заголовок `Idempotency-Key` обязателен:
повтор с тем же ключом возвращает тот же платёж (200), второго списания нет.

## 3. Скрипты проверки

Все запускаются из корня репозитория на работающей системе. Тестовые события скрипты отменяют сами; остатки
прерванных прогонов: `BASE_URL=http://localhost:8090 ./scripts/cleanup-test-events.sh`.

| Команда | Что проверяет | Время |
|---|---|---|
| `BASE_URL=http://localhost:8090 ./scripts/e2e-smoke.sh` | весь API: роли, 401/403, чужие данные, бронь → оплата → билет → QR, возвраты, отмена события, 10 параллельных броней, кража refresh, лимиты | ~1 мин |
| `cd frontend && node scripts/e2e.mjs http://localhost:3000` | сайт в настоящем Chrome: регистрация, места, отказ карты, оплата, QR, кабинет, возврат, выход; ошибки консоли и вёрстка на 3 ширинах | ~2 мин |
| `./scripts/resilience-check.sh` | отказоустойчивость: по очереди останавливает 14 компонентов и проверяет, что работает (раздел 4) | ~20–25 мин |
| `./scripts/resilience-check.sh --only payment-service` | то же для одного компонента | ~1–2 мин |
| `./scripts/resilience-check.sh --quick` | только 6 сервисов и Redis, без повторных проб после старта | ~8 мин |

`resilience-check.sh` сам поднимает всё обратно (в том числе после Ctrl-C), ждёт healthy, отменяет своё событие и
пишет отчёт в [resilience-report.md](resilience-report.md) (для `--only`/`--quick` — в `docs/resilience-report.partial.md`, он не коммитится). Код выхода 0 — все отказы в пределах ожидаемого
(известное ограничение с postgres-seat, см. раздел 4, отмечается `~` и не считается ошибкой).

## 4. Отказоустойчивость: что работает, если выключить один компонент

Итог `./scripts/resilience-check.sh` (полный отчёт с задержками — [resilience-report.md](resilience-report.md)).
Компонент останавливается на ~5 с; «503» — быстрый отказ в формате Problem (`code`), без 500/504 и зависаний.

| Остановлен | Перестаёт работать | Продолжает работать |
|---|---|---|
| identity-service, postgres-identity | вход, refresh, `/users/me` | всё остальное по уже выданным токенам: афиша, места, бронь, оплата, билеты, QR |
| event-service, postgres-event | афиша, карточка, места, сводка, новая бронь, оплата (seat-service проверяет, что событие не отменено; деньги не списываются) | вход, мои билеты; проверка QR — пока владелец события в кэше ticket-service |
| seat-service, postgres-seat | места, сводка, новая бронь, оплата | афиша, вход, билеты, QR |
| booking-service, postgres-booking | новая бронь, оплата | афиша, места, вход, билеты, QR |
| payment-service, postgres-payment | только оплата | всё остальное |
| ticket-service, postgres-ticket | мои билеты, QR; оплата отвечает 503 `BOOKING_CONFIRMATION_PENDING` — деньги списаны, билет выпускает job после старта | афиша, места, вход, бронь |
| redis | ничего (лимиты gateway пропускают запросы, `/api/auth/**` — локальный лимит) | всё |
| web | сайт (нет соединения) | весь API через gateway |

После `docker compose start` компонент снова healthy за 8–20 с, все пробы проходят. Остановка базы даёт 503 через ~5 с
(таймаут Hikari).

Исправлено по итогам проверки (ветка `chore/release-check`): остановленный сервис давал 500 вместо 503 (у
остановленного контейнера нет DNS-имени); простой identity дольше 5 минут давал 401 на все уже выданные токены
(кэш JWKS истекал) — теперь ключи используются до 30 минут.

Ограничения, найденные проверкой:
- Если identity лежит **дольше ~4 минут**, истекают сервисные токены (живут 5 мин): места, сводка, бронь и оплата
  отвечают 503, вход невозможен. Билеты и QR по уже выданным токенам работают (ключи JWKS остаются в кэше до 30 мин).
- Когда лежит только postgres-seat, новая бронь отвечает 503 через ~10 с (ожидание базы при hold и при
  компенсирующем release).
- Gateway — единая точка входа: без него недоступен весь API (в проверку не входит).

## 5. Бэкапы, логи, метрики

```bash
./scripts/backup-db.sh                    # все 6 баз -> backups/<сервис>/<сервис>_db-<UTC>.dump (хранятся 7 последних)
./scripts/backup-db.sh payment            # одна база
./scripts/restore-db.sh payment backups/payment/payment_db-<UTC>.dump   # восстановить одну базу (сервис стоит секунды)
docker compose logs -f booking-service    # логи сервиса (Ctrl-C — выйти); --since 10m — за последние 10 минут
docker compose logs -f --tail 100 api-gateway web
docker compose exec api-gateway wget -qO- localhost:9091/actuator/prometheus | grep -E '^(http_server|payments|auth)'
docker compose exec payment-service wget -qO- localhost:9091/actuator/health
```

Метрики (`:9091/actuator/prometheus`) доступны только внутри сети compose. Для поиска одного запроса по всем
сервисам: `traceId` есть в каждой строке лога и в теле ответов 5xx (`docker compose logs | grep <traceId>`).

## 6. Автотесты (для разработчиков)

### Как запускать

```bash
./mvnw clean verify                       # все модули: unit + integration (нужен Docker)
./mvnw -pl seat-service -am verify        # один сервис (флаг -am собирает и модуль common)
docker compose up -d --build --wait && ./scripts/e2e-smoke.sh   # сквозной сценарий
```

### Что покрыто (backend: 108 тестов, проверено 2026-11-23)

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

### Веб-сайт (`frontend/`)

- `npm test`: unit-тесты (API-клиент с обновлением токена, правила мест, форматирование, словари, тексты ошибок).
- `npm run e2e`: настоящий Chrome против запущенной системы. Проверяет регистрацию, выбор мест, бронь, отказ
  тестовой карты, успешную оплату, билеты с QR, сохранение сессии после перезагрузки и выход. Падает на ошибках
  консоли (в том числе на нарушениях CSP) и на горизонтальной прокрутке.
- В CI работает отдельная задача `frontend` (lint, типы, тесты, сборка), а e2e сайта запускается после
  `docker compose up`.

### Правила

- Падающий тест не отключается — исправляется код или тест с объяснением.
- Каждое новое бизнес-правило — тест на правило и на граничный случай.
- Конкурентные сценарии проверяются потоками с общим стартом (`CountDownLatch`) на реальной БД.
