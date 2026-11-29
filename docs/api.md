# API

Все внешние запросы идут через gateway: `http://localhost:8080` (порт задаётся `GATEWAY_HOST_PORT`).
Готовые запросы для IntelliJ HTTP Client / VS Code REST Client: [docs/http/](http/).

**Swagger UI:** `http://localhost:8080/swagger-ui.html` — одна страница для всех сервисов.
- **Как устроено.** Каждый сервис публикует OpenAPI-описание `/v3/api-docs`, gateway отдаёт его как `/api-docs/<сервис>`.
- **«Try it out».** Запросы уходят через gateway.
- **Авторизация.** Токен из `POST /api/auth/login` вставляется в «Authorize».
- **Что не показано.** Внутренние `/internal/**` эндпоинты в описание не попадают.
- **Production.** Отключается переменными `SPRINGDOC_SWAGGER_UI_ENABLED=false` (gateway)
  и `SPRINGDOC_API_DOCS_ENABLED=false` (сервисы).

Общие правила:

- JSON, UTF-8. Время — ISO-8601. В ответах всегда UTC (`2026-12-22T12:00:00Z`), на вход можно со смещением (`+05:00`).
- Деньги — целые числа в минимальных единицах: `priceMinor`/`amountMinor` в тийинах (`15000000` = 150 000 сум).
- Аутентификация — заголовок `Authorization: Bearer <accessToken>` (см. «Auth» ниже). Без токена открыты
  только `/api/auth/**` и чтение мероприятий и мест. Подробнее: [security.md](security.md).
- Заголовок `X-User-Id` от клиента игнорируется: пользователь всегда берётся из токена.
- Примеры ответов ниже получены с работающей системы.

## Формат ошибок

Все ошибки (сервисов и самого gateway) — Problem Details (RFC 9457) + поле `code`:

```json
{
  "title": "Bad Request",
  "status": 400,
  "detail": "Request validation failed",
  "instance": "/api/events",
  "code": "VALIDATION_FAILED",
  "timestamp": "2026-11-22T12:35:21.038976794Z",
  "errors": { "title": "must not be blank", "startsAt": "must not be null" }
}
```

Клиент должен опираться на `status` и `code`, а не на текст `detail`. Ответы 5xx сервисов содержат ещё `traceId`:
по нему запрос находится в логах всех сервисов. Каждый ответ gateway содержит заголовок `X-Request-Id` (значение
клиента, если оно похоже на id: 1–64 символа `A-Za-z0-9._-`, иначе новый UUID).

| HTTP | code | Когда |
|---|---|---|
| 400 | `VALIDATION_FAILED` | Неверные поля (`errors` — по полям) |
| 400 | `BAD_REQUEST` | Некорректный JSON, нет обязательного заголовка, неверный тип параметра |
| 401 | `UNAUTHORIZED` | Нет токена |
| 401 | `INVALID_TOKEN` | Токен поддельный, просрочен или выдан не для этой системы — обновите (`/api/auth/refresh`) или войдите заново |
| 403 | `FORBIDDEN` | Токен верный, но не хватает роли |
| 403 | `PASSWORD_CHANGE_REQUIRED` | Первый администратор ещё не сменил пароль из `.env`: доступны только `POST /api/auth/change-password`, `GET /api/users/me` и `/api/auth/**` |
| 429 | `RATE_LIMITED` | Слишком много запросов (заголовок `Retry-After`) |
| 404 | `NOT_FOUND` | Нет такого пути (gateway или сервис) |
| 404 | `EVENT_NOT_FOUND`, `SEAT_NOT_FOUND`, `BOOKING_NOT_FOUND`, `PAYMENT_NOT_FOUND`, `TICKET_NOT_FOUND` | Нет ресурса (чужие бронь/платёж тоже дают 404) |
| 409 | см. по сервисам | Нарушено бизнес-правило / конкурентный конфликт |
| 409 | `CONCURRENT_MODIFICATION` | Ресурс изменён параллельным запросом — повторите |
| 422 | `IDEMPOTENCY_KEY_REUSED` | `Idempotency-Key` уже использован для другого запроса |
| 503 | `SERVICE_UNAVAILABLE`, `*_SERVICE_UNAVAILABLE` | Сервис недоступен |
| 503 | `BOOKING_CONFIRMATION_PENDING` | Оплата прошла, бронь ещё не подтверждена — сервер повторит сам (через ~30 с, затем с удвоением паузы до 30 мин, всего 10 попыток), можно повторить тот же запрос |
| 504 | `GATEWAY_TIMEOUT` | Сервис не начал отвечать вовремя: `POST /api/payments` и `POST /api/bookings/{id}/refund` — 40 с, остальное — 20 с |
| 500 | `INTERNAL_ERROR` | Непредвиденная ошибка |

## Auth и пользователи — `/api/auth`, `/api/users` (identity-service)

| Метод | Путь | Ответ |
|---|---|---|
| POST | `/api/auth/register` `{"email","password"}` | 201, пользователь с ролью `USER` / 409 `EMAIL_ALREADY_REGISTERED` / 400 `PASSWORD_TOO_SHORT`, `PASSWORD_TOO_LONG`, `PASSWORD_TOO_COMMON` |
| POST | `/api/auth/login` `{"email","password"}` | 200, токены / 401 `INVALID_CREDENTIALS` / 403 `ACCOUNT_BLOCKED` (только при верном пароле) / 429 `ACCOUNT_LOCKED` (5 неверных паролей подряд, 15 минут; одинаково для любого e-mail) |
| POST | `/api/auth/refresh` `{"refreshToken"}` | 200, новая пара токенов / 401 `INVALID_REFRESH_TOKEN` (в т.ч. семья старше 90 дней) / 403 `ACCOUNT_BLOCKED` |
| POST | `/api/auth/logout` `{"refreshToken"}` | 204 (всегда) |
| POST | `/api/auth/change-password` `{"currentPassword","newPassword"}` | **с access token**; 200, новые токены (все другие сессии завершены) / 400 `INVALID_CURRENT_PASSWORD`, `PASSWORD_TOO_*`, `PASSWORD_UNCHANGED` (новый = текущий) / 401 / 429 `ACCOUNT_LOCKED` |
| GET | `/api/users/me` | 200, свой профиль (`status`: `ACTIVE`/`BLOCKED`) |
| PUT | `/api/users/{id}/roles` `{"roles":["ORGANIZER"]}` | 200 (только `ADMIN`; `USER` сохраняется всегда; если роль забрали — все refresh-сессии пользователя отзываются) / 409 `CANNOT_REMOVE_OWN_ADMIN`, `LAST_ADMIN` / 404 `USER_NOT_FOUND` |
| POST | `/api/users/{id}/block`, `/api/users/{id}/unblock` | 200, пользователь (только `ADMIN`, проверяется по БД; блокировка отзывает все refresh-сессии, access token живёт до `exp` ≤ 15 мин) / 409 `CANNOT_BLOCK_SELF`, `LAST_ADMIN` / 403 `ACCOUNT_BLOCKED` (актор заблокирован) / 404 `USER_NOT_FOUND` |
| GET | `/api/admin/audit?page=0&size=20&actor=<uuid>&action=ROLES_CHANGED` | 200, `PageResponse` записей `{id, actorId, action, targetType, targetId, details, ip, createdAt}`, новые первыми (только `ADMIN`; `action`: `ADMIN_BOOTSTRAP`, `ROLES_CHANGED`, `USER_BLOCKED`, `USER_UNBLOCKED`, `PASSWORD_CHANGED`, `REFRESH_TOKEN_REUSE`; `size` ≤ 100) |

Пароль: 8–72 символа и не больше 72 байт в UTF-8. E-mail не зависит от регистра.

Токены:

```json
{"accessToken":"eyJraWQiOi...","tokenType":"Bearer","expiresIn":900,"refreshToken":"Qm9...","refreshExpiresIn":2592000,"mustChangePassword":false}
```

- `expiresIn` и `refreshExpiresIn` указаны в секундах.
- `mustChangePassword: true` (у первого администратора до смены пароля из `.env`): access token работает только для
  `POST /api/auth/change-password` и `GET /api/users/me` (там же поле `mustChangePassword`), остальное —
  `403 PASSWORD_CHANGE_REQUIRED`. После смены пароля приходят новые токены без ограничения.
- На `/api/auth/**` заголовок `Authorization` не нужен и игнорируется (кроме `/api/auth/change-password`).
- **Режим cookie (веб-сайт).** С заголовком `X-Refresh-Mode: cookie` у `login`, `refresh` и `logout`
  refresh-токен не попадает в JSON: он приходит в cookie `chipta_refresh` (`HttpOnly`, `Secure`,
  `SameSite=Strict`, `Path=/api/auth`). `refresh` и `logout` в этом режиме читают токен из cookie, тело не
  нужно. Без заголовка cookie не читается — так кросс-сайтовые запросы не могут им воспользоваться.
- Refresh token одноразовый: после `/refresh` используйте новый. Повторная отправка старого токена отзывает
  все токены этой сессии, и пользователю нужно войти заново.
- Новые роли появляются в токене после refresh или повторного входа.

Пользователь: `{"id":"0d7d9f24-...","email":"alice@example.com","roles":["USER"],"createdAt":"..."}` — `id` равен
`userId` в бронях, платежах и билетах.

## Events — `/api/events`

| Метод | Путь | Ответ |
|---|---|---|
| POST | `/api/events` | 201 + `Location` (роль `ORGANIZER` или `ADMIN`; создатель становится владельцем) / 409 `EVENT_STATUS_TRANSITION_INVALID` |
| GET | `/api/events?status=PUBLISHED&page=0&size=20` | 200, страница (size ≤ 100), сортировка по `startsAt` (ближайшие первыми); черновики — только свои (`ADMIN` — все); фильтры — ниже / 400 `INVALID_DATE_RANGE`, `VALIDATION_FAILED` |
| GET | `/api/events/{id}` | 200 / 404 (в том числе чужой `DRAFT`) |
| PUT | `/api/events/{id}` | 200 (полное обновление, владелец или `ADMIN`; для других 404) / 409 `EVENT_STATUS_FINAL`, `EVENT_STATUS_TRANSITION_INVALID`, `EVENT_NOT_STARTED` / 400 `EVENT_START_IN_PAST` |

Владелец мероприятия — организатор, который его создал (`organizer_id`, в ответе API не показывается).
Изменить мероприятие и добавить в него места может только владелец или `ADMIN`; для других организаторов
мероприятие отвечает `404 EVENT_NOT_FOUND`, как несуществующее. Мероприятия, созданные до появления
владельцев (демо-данные), принадлежат администраторам: их меняет только `ADMIN`.

Создание (`status` необязателен, по умолчанию `DRAFT`; можно только `DRAFT` или `PUBLISHED`; `startsAt` должен быть в будущем):

```json
{"title":"Jazz Night","description":"Live jazz","venue":"Tashkent","startsAt":"2027-01-20T19:00:00+05:00","status":"PUBLISHED"}
```

Поля афиши (все необязательные):

| Поле | Правило | По умолчанию |
|---|---|---|
| `imageUrl` | путь на нашем сайте (`/images/events/x.webp`, не `//host`) или `https://...`; до 500 символов; `javascript:`, `data:`, `http:` — 400; `""` = без картинки | `null` |
| `category` | `CLUB`, `CONCERT`, `OPEN_AIR`, `PARTY`, `FESTIVAL`, `STANDUP`, `JAZZ`, `OTHER` | `OTHER` |
| `lineup` | имена артистов по порядку афиши, до 20, каждое до 100 символов (повтор убирается) | `[]` |
| `ageLimit` | 0–21 | `null` (не указан) |
| `city` | до 100 символов | `Tashkent` |
| `tags` | до 10 меток по 30 символов; повтор (в любом регистре) убирается, остаётся первое написание | `[]` |

```json
{"title":"Techno Night","venue":"Club","startsAt":"2027-01-20T23:00:00+05:00","status":"PUBLISHED","imageUrl":"/images/events/techno-green-lasers-card.webp","category":"CLUB","lineup":["DJ One","DJ Two"],"ageLimit":18,"city":"Tashkent","tags":["techno"]}
```

В `PUT` поля афиши тоже необязательны: не переданное (или `null`) поле **не меняется** — старый клиент, который
только отменяет мероприятие, их не сотрёт. `imageUrl: ""` убирает картинку, `[]` очищает `lineup`/`tags`;
`ageLimit` можно только изменить (`0` — без ограничения).

Ответ:

```json
{"id":1,"title":"Jazz Night Tashkent","description":"Вечер живого джаза в большом зале...","venue":"Дворец искусств «Туркистон»","startsAt":"2026-12-24T14:30:00Z","status":"PUBLISHED","imageUrl":"/images/events/jazz-quartet-stage-card.webp","category":"JAZZ","lineup":["Tashkent Jazz Quartet","Silk Road Big Band"],"ageLimit":12,"city":"Tashkent","tags":["jazz","live","demo"],"createdAt":"2026-11-22T12:31:02.003148Z","updatedAt":"2026-11-22T12:31:02.003148Z"}
```

`lineup` и `tags` всегда массивы (возможно пустые), `imageUrl` и `ageLimit` могут быть `null`.
Фото с нашего сайта хранятся как путь к карточке `/images/events/<slug>-card.webp`; обложка (`-cover.webp`),
малая карточка (`-sm.webp`) и заглушка (`-blur.webp`) лежат рядом с тем же slug — сайт будет брать их по этому
соглашению с этапа афиши (пока UI фото не показывает; `frontend/README.md`, «Event images»).

Список (пример): `{"items":[...],"page":0,"size":20,"totalElements":3,"totalPages":1}`. Фильтры (все необязательные,
объединяются через И; правила видимости черновиков действуют поверх них):

| Параметр | Что делает |
|---|---|
| `status` | точный статус |
| `category` | один или несколько жанров: `category=CLUB,JAZZ` или `category=CLUB&category=JAZZ`; неизвестный — 400 `BAD_REQUEST` |
| `from`, `to` | начало в диапазоне `[from, to)`, ISO-8601 (`2027-01-01T00:00:00Z`); `from` ≥ `to` — 400 `INVALID_DATE_RANGE` |
| `city` | город без учёта регистра |
| `q` | часть названия, площадки или имени одного артиста, без учёта регистра (до 100 символов; `%` и `_` — обычные символы) |
| `upcoming=true` | только `PUBLISHED`, которые ещё не начались |

Пример: `GET /api/events?upcoming=true&category=CLUB,PARTY&from=2027-01-01T00:00:00Z&to=2027-02-01T00:00:00Z&city=Tashkent&q=dj`.

Статусы и переходы:

| Из | В | Условие |
|---|---|---|
| — (создание) | `DRAFT`, `PUBLISHED` | иначе 409 `EVENT_STATUS_TRANSITION_INVALID` |
| `DRAFT` | `PUBLISHED`, `CANCELLED` | публикация — только если `startsAt` в будущем (иначе 400 `EVENT_START_IN_PAST`) |
| `PUBLISHED` | `CANCELLED`, `COMPLETED` | `COMPLETED` — только после начала (иначе 409 `EVENT_NOT_STARTED`) |
| `CANCELLED`, `COMPLETED` | — | финальные: мероприятие больше не меняется (409 `EVENT_STATUS_FINAL`) |

Остальные переходы (например, `PUBLISHED` → `DRAFT`) — 409 `EVENT_STATUS_TRANSITION_INVALID`. Тот же статус
можно оставить и поменять остальные поля. Новое значение `startsAt` должно быть в будущем (400 `EVENT_START_IN_PAST`).

- `DRAFT` видят только владелец и `ADMIN`; `PUBLISHED` можно бронировать.
- Фоновая задача раз в 5 минут переводит `PUBLISHED` в `COMPLETED` через 12 часов после начала
  (`event.completion.interval`, `event.completion.after-start`): времени окончания у мероприятия нет.
- Отмена (`CANCELLED`) пока только меняет статус; возвраты и отмена билетов — отдельный этап.

## Seats — `/api/seats`

| Метод | Путь | Ответ |
|---|---|---|
| POST | `/api/seats` | 201, список созданных мест (владелец мероприятия или `ADMIN`, в том числе в `DRAFT`) / 404 `EVENT_NOT_FOUND` (нет мероприятия или оно чужое) / 409 `SEAT_ALREADY_EXISTS`, `EVENT_NOT_OPEN`, `SEAT_LIMIT_REACHED` (больше 5000 мест у мероприятия) / 400 `DUPLICATE_SEAT_IN_REQUEST` |
| GET | `/api/seats?eventId=1&availableOnly=true` | 200, все места мероприятия одним списком (не больше 5000 — предел мест у мероприятия) / 404 `EVENT_NOT_FOUND` (нет мероприятия; места `DRAFT` видят только его организатор и `ADMIN`) |
| GET | `/api/seats/summary?eventIds=1,2,3` | 200, цены и свободные места до 100 мероприятий одним запросом (для карточек афиши); чужие `DRAFT` и несуществующие мероприятия просто не попадают в список / 400 `VALIDATION_FAILED` (больше 100 id, id ≤ 0) |
| GET | `/api/seats/{id}` | 200 / 404 (то же правило для `DRAFT`) |
| GET | `/api/seats/{id}/availability` | 200 / 404 |

Создание (до 500 мест за запрос, `currency` по умолчанию `UZS`):

```json
{"eventId":1,"seats":[{"rowLabel":"A","seatNumber":1,"priceMinor":15000000},{"rowLabel":"A","seatNumber":2,"priceMinor":15000000}]}
```

Место: `{"id":1,"eventId":1,"rowLabel":"A","seatNumber":1,"priceMinor":20000000,"currency":"UZS","status":"AVAILABLE","heldUntil":null}`

Доступность: `{"seatId":1,"eventId":1,"available":true,"status":"AVAILABLE"}`

`status` — эффективный: просроченный hold показывается как `AVAILABLE`.

Сводка для карточек (порядок — как в запросе; считается одним `GROUP BY` в seat-service, видимость проверяется
одним запросом к event-service):

```json
[{"eventId":7,"minPriceMinor":20000000,"maxPriceMinor":30000000,"minAvailablePriceMinor":30000000,"currency":"UZS","totalSeats":2,"availableSeats":1},
 {"eventId":8,"minPriceMinor":null,"maxPriceMinor":null,"minAvailablePriceMinor":null,"currency":null,"totalSeats":0,"availableSeats":0}]
```

- `minPriceMinor`/`maxPriceMinor` — по всем местам; `minAvailablePriceMinor` — самое дешёвое свободное место
  («от ...»), `null` — свободных нет (sold out) или мероприятие `CANCELLED`/`COMPLETED`.
- Цены и `currency` — `null`, если мест ещё нет или у мероприятия места в разных валютах (количества считаются всё равно).
- `availableSeats` — свободные сейчас (просроченный hold считается свободным); у `CANCELLED`/`COMPLETED` всегда `0`.
  Начавшееся `PUBLISHED` мероприятие уже не бронируется — это видно по его `startsAt`.

## Bookings — `/api/bookings` (нужен токен; доступны только свои брони)

| Метод | Путь | Ответ |
|---|---|---|
| POST | `/api/bookings` `{"seatId":21}` | 201 `PENDING` / 409 `SEAT_NOT_AVAILABLE`, `EVENT_NOT_BOOKABLE`, `SEAT_ALREADY_BOOKED`, `BOOKING_LIMIT_REACHED` (уже 10 неоплаченных мест этого мероприятия) / 404 `SEAT_NOT_FOUND` |
| GET | `/api/bookings?page=0&size=20` | 200, свои брони, новые первыми: `{items, page, size, totalElements, totalPages}` (`size` ≤ 100) |
| GET | `/api/bookings/{id}` | 200 (только своя бронь, иначе 404) |
| POST | `/api/bookings/{id}/cancel` | 200 `CANCELLED` (повтор безопасен) / 409 `BOOKING_NOT_CANCELLABLE` |
| POST | `/api/bookings/{id}/refund` | 200 `REFUNDED` (или `REFUNDING`, пока сервер повторяет шаг; повтор безопасен) / 404 чужая бронь / 409 `BOOKING_NOT_REFUNDABLE` (не оплачена), `EVENT_ALREADY_STARTED`, `TICKET_ALREADY_USED` |

```json
{"id":1,"userId":"0d7d9f24-3fe7-43e3-9fd6-f484aa55543a","eventId":4,"seatId":21,"amountMinor":15000000,"currency":"UZS","status":"CONFIRMED","expiresAt":"2026-11-22T12:42:29.046724Z","paymentId":1,"ticketId":"57394ca9-564f-4a4d-9db8-a55f99aca0c6","createdAt":"2026-11-22T12:32:29.046724Z","updatedAt":"2026-11-22T12:32:30.066521Z"}
```

Неоплаченная бронь держит место `BOOKING_HOLD_DURATION` (по умолчанию 10 минут), затем становится `EXPIRED`.
Отменить можно только `PENDING`-бронь, по которой ещё не началась оплата. Одновременно у пользователя может быть
не больше 10 неоплаченных броней одного мероприятия (одна бронь = одно место).

Возврат (ADR 0011): оплаченную бронь владелец может вернуть полностью до начала мероприятия. Сервер отменяет билет
(его QR больше не проходит: `TICKET_CANCELLED`), возвращает деньги (платёж → `REFUND_PENDING` → `REFUNDED`) и
снова выставляет место на продажу; бронь → `REFUNDED`, `refundReason` = `USER_REQUEST`. Если шаг не удался (сервис
недоступен), бронь остаётся `REFUNDING` и сервер доводит возврат сам. При отмене мероприятия все его брони
закрываются автоматически (обычно в течение 30 с): неоплаченные → `CANCELLED`, оплаченные → `REFUNDED` с
`refundReason` = `EVENT_CANCELLED`; платёж, начатый до отмены, не продаёт место и возвращается.

## Payments — `/api/payments` (нужен токен; заголовок `Idempotency-Key` обязателен)

| Метод | Путь | Ответ |
|---|---|---|
| POST | `/api/payments` `{"bookingId":1,"cardToken":"tok_success"}` | 201 новый платёж / 200 повтор с тем же ключом |
| GET | `/api/payments?page=0&size=20` | 200, свои платежи, новые первыми (`size` ≤ 100) |
| GET | `/api/payments/{id}` | 200 (только свой платёж) |

Сумма берётся из брони, клиент её не передаёт. Mock-провайдер: `tok_fail` — отказ (`FAILED`, `CARD_DECLINED`),
любой другой токен — успех. Ошибки: 404 `BOOKING_NOT_FOUND`, 409 `BOOKING_NOT_PAYABLE`, `BOOKING_EXPIRED`
(срок брони проверяет booking-service по своим часам до списания), `BOOKING_PAYMENT_MISMATCH`,
`PAYMENT_ALREADY_EXISTS`, 422 `IDEMPOTENCY_KEY_REUSED` (ключ принадлежит пользователю: у разных пользователей
одинаковые ключи не мешают друг другу), 503 `BOOKING_CONFIRMATION_PENDING`, `PAYMENT_PENDING`.

```json
{"id":1,"bookingId":1,"amountMinor":15000000,"currency":"UZS","status":"SUCCESS","providerReference":"mock_7396a721-8fb1-4768-b0c3-33e6bee4f4af","failureReason":null,"bookingConfirmed":true,"needsAttention":false,"createdAt":"2026-11-22T12:32:29.593444Z","updatedAt":"2026-11-22T12:32:30.076566Z"}
```

`status`:
- `PENDING` — провайдер ещё не ответил (или ответ потерян): сервер сам спросит провайдера, клиент может повторить
  запрос с тем же ключом или опрашивать бронь;
- `SUCCESS` — деньги списаны (`bookingConfirmed` — бронь подтверждена);
- `FAILED` — отказ провайдера или бронь нельзя оплатить, деньги не списаны; новая попытка — с новым ключом;
- `REFUND_PENDING` — бронь нельзя подтвердить, возврат ещё выполняется (сервер повторяет его сам);
- `REFUNDED` — деньги возвращены (`failureReason` содержит причину).

`needsAttention: true` — сервер перестал повторять фоновый шаг (постоянная ошибка или слишком много попыток),
платёж разбирает поддержка.

## Tickets — `/api/tickets` (нужен токен)

| Метод | Путь | Ответ |
|---|---|---|
| GET | `/api/tickets/{ticketId}` | 200 (владелец или `ADMIN`) / 404 |
| GET | `/api/tickets?bookingId=1` | 200 (владелец или `ADMIN`) / 404 |
| GET | `/api/tickets?page=0&size=20` | 200, свои билеты, новые первыми (`size` ≤ 100) |
| POST | `/api/tickets/validate` `{"qrToken":"...","eventId":4}` | организатор этого мероприятия или `ADMIN` (иначе 403 `FORBIDDEN`); 200, результат в `valid`; успешная проверка гасит билет (`USED`) |

```json
{"id":"57394ca9-564f-4a4d-9db8-a55f99aca0c6","bookingId":1,"userId":"0d7d9f24-3fe7-43e3-9fd6-f484aa55543a","eventId":4,"seatId":21,"qrToken":"gbTYbvmcgNTxAo67NbLTsuZZnPbb5szza0FxwGfNjh8","status":"VALID","issuedAt":"2026-11-22T12:32:30.013135Z"}
```

Проверка на входе — одноразовая: первый успешный ответ переводит билет в `USED` одним условным
`UPDATE` (два сканера одновременно не пропустят один билет дважды).

- первый скан: `{"valid":true,"reason":null,"ticketId":"...","status":"USED","eventId":4,"seatId":21,"usedAt":"2026-11-28T18:00:00Z"}`;
- повторный скан: `{"valid":false,"reason":"TICKET_ALREADY_USED",...,"status":"USED","usedAt":"<время первого скана>"}`;
- билет другого события (`eventId` не совпал): `{"valid":false,"reason":"WRONG_EVENT"}` без данных билета — билет не гасится;
- отменённый билет: `reason` = `TICKET_CANCELLED`; неизвестный токен: `{"valid":false,"reason":"UNKNOWN_TOKEN",...}`.

`eventId` обязателен (400 без него). Проверять билеты может `ADMIN` (любое мероприятие) или `ORGANIZER` —
только своего мероприятия; чужое, несуществующее или принадлежащее администраторам мероприятие — 403 `FORBIDDEN`.
Владельца ticket-service узнаёт у event-service один раз и запоминает (владелец не меняется). Если event-service
недоступен, организатор ещё не проверенного мероприятия получает 503 `EVENT_SERVICE_UNAVAILABLE`.

`qrToken` — `HMAC-SHA256(QR_TOKEN_SECRET, ticketId)`, Base64URL, 43 символа. В БД хранится только
SHA-256 токена (`qr_token_hash`), поэтому дамп базы без секрета не даёт рабочих QR; владелец получает
токен заново при каждом чтении билета. Смена `QR_TOKEN_SECRET` аннулирует все выданные QR. Билеты,
выпущенные до этого изменения (случайный токен в открытом виде), миграция V3 перевыпускает с новым
токеном и удаляет открытую колонку — их старые QR больше не действуют.

**Изменение контракта:** раньше `validate` был повторяемой проверкой без `eventId` и с причиной
`TICKET_USED`; теперь он гасит билет, требует `eventId`, причина — `TICKET_ALREADY_USED`. Сам QR-код
(картинку) строит клиент из этой строки.

## Health

`GET /actuator/health` (а также `/actuator/health/liveness`, `/actuator/health/readiness`) на gateway и каждом сервисе.

## Внутренний API (не доступен через gateway)

Все вызовы `/internal/**` требуют сервисный токен (роль `SERVICE`), который сервис получает в identity-service
по своему `clientId`/`clientSecret`.

| Сервис | Метод и путь | Кто вызывает |
|---|---|---|
| identity | `POST /internal/auth/token` `{clientId, clientSecret}` → `{accessToken, expiresIn}` | booking, payment, seat, ticket |
| identity | `GET /.well-known/jwks.json` — публичные ключи | gateway, все сервисы |
| event | `GET /internal/events/{id}` → `{id, status, startsAt, organizerId}` (любой статус, `organizerId` = `null` у мероприятий администраторов) / 404 | seat, ticket, booking |
| event | `GET /internal/events?ids=1,2,3` → `[{id, status, startsAt, organizerId}, ...]` (до 100 id, неизвестные пропускаются) | seat (сводка `/api/seats/summary`) |
| event | `GET /internal/events/cancelled?since=<ISO>` → `[id, ...]` (отменённые с этого момента, до 1000) | booking |
| seat | `POST /internal/seats/{id}/hold` `{holdToken, heldUntil}` | booking |
| seat | `POST /internal/seats/{id}/sell` `{holdToken}` (409 `EVENT_NOT_BOOKABLE`, если мероприятие отменено/завершено) | booking |
| seat | `POST /internal/seats/{id}/release` `{holdToken}` → 204 | booking |
| seat | `POST /internal/seats/{id}/return` `{holdToken}` → 204 (проданное место снова в продаже после возврата) | booking |
| ticket | `POST /internal/tickets` `{bookingId,userId,eventId,seatId}` → 201 / 200 | booking |
| ticket | `POST /internal/tickets/{id}/cancel` `{bookingId}` → 200 `CANCELLED` / 409 `TICKET_ALREADY_USED` | booking |
| payment | `POST /internal/payments/{id}/refund` `{bookingId, reason}` → 200 `REFUND_PENDING`/`REFUNDED` / 409 `PAYMENT_NOT_REFUNDABLE` | booking |
| booking | `GET /internal/bookings/{id}` | payment |
| booking | `POST /internal/bookings/{id}/confirm` `{paymentId}` | payment |
