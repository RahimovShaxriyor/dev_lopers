# Безопасность

Решения: [ADR 0006](decisions/0006-identity-service-jwt.md), [0007](decisions/0007-rate-limiting-redis.md),
[0008](decisions/0008-security-implementation.md).

## Как это работает

```mermaid
sequenceDiagram
    participant C as Клиент
    participant G as api-gateway
    participant I as identity-service
    participant B as booking-service
    participant S as seat-service

    C->>G: POST /api/auth/login {email, password}
    G->>I: (rate limit по IP)
    I-->>C: accessToken (JWT, 15 мин) + refreshToken (30 дней)
    C->>G: POST /api/bookings, Authorization: Bearer accessToken
    G->>G: подпись RS256 (JWKS), exp, iss, aud, X-User-* из токена
    G->>B: запрос + тот же токен
    B->>B: снова проверяет токен, userId = sub
    B->>S: /internal/seats/** + сервисный токен (роль SERVICE)
    S->>S: проверяет токен, нужна роль SERVICE
```

- **Пароли:** BCrypt, от 8 символов, не больше 72 байт (ограничение BCrypt), не из списка ~2100 самых частых
  (`400 PASSWORD_TOO_COMMON`). На неизвестный e-mail и на неверный пароль — одинаковый ответ
  `401 INVALID_CREDENTIALS` и одинаковое время ответа. Смена пароля: `POST /api/auth/change-password` (нужен
  текущий пароль; все сессии завершаются). «Забыли пароль» нет (нужен SMTP, отложено).
- **Lockout:** 5 неверных паролей подряд для одного e-mail (в том числе несуществующего) → 15 минут
  `429 ACCOUNT_LOCKED`, даже с верным паролем; ответ одинаковый для любого e-mail. В лог пишется
  `login_failed emailHash=… ip=… reason=…` (без e-mail и пароля). ADR 0012.
- **Блокировка:** `POST /api/users/{id}/block|unblock` (`ADMIN`) — вход и refresh отказывают `403 ACCOUNT_BLOCKED`,
  все refresh-сессии отзываются; выданный access token живёт до своего `exp` (≤ 15 минут).
- **Audit log:** смены ролей, блокировки, смена пароля, кража refresh-токена, создание первого админа —
  `GET /api/admin/audit` (`ADMIN`).
- **Access token (JWT RS256):** `iss`, `aud`, `sub` (id пользователя, UUID), `iat`, `exp`, `jti`, `roles`.
  Персональных данных (e-mail) в токене нет. Токен без `exp`, с чужим `iss`/`aud`, просроченный (допуск 60 с)
  или с неверной подписью отклоняется: `401 INVALID_TOKEN`.
- **Refresh token:** ротация при каждом использовании. Повторное использование старого токена отзывает все
  токены этой сессии (семьи). `POST /api/auth/logout` отзывает семью. Семья живёт не больше 90 дней от входа.
  Понижение роли, блокировка и смена пароля отзывают все семьи пользователя.
- **Роли:** `USER` (все), `ORGANIZER` (мероприятия, места, проверка билетов), `ADMIN` (всё + назначение ролей),
  `SERVICE` (только сервисы, только `/internal/**`).
- **Владелец мероприятия:** у мероприятия есть `organizer_id` (кто создал). Менять мероприятие, добавлять места и
  проверять билеты на входе может только владелец или `ADMIN`; для чужого организатора мероприятие отвечает
  404 (`EVENT_NOT_FOUND`), проверка билета — 403. Черновик (`DRAFT`) видят только владелец и `ADMIN`.
  Мероприятия без владельца (созданные до появления владельцев, демо-данные) принадлежат администраторам.
  seat-service и ticket-service узнают владельца через `GET /internal/events/{id}` (сервисный токен).
- **Защита в глубину:** токен проверяют и gateway, и каждый сервис. Даже прямой запрос на порт сервиса без токена
  получает 401, а `/internal/**` без сервисного токена — 401/403.
- **Кто вызывает `/internal/**`:** сервисный токен содержит `sub = service:<clientId>`. Каждый сервис пускает к своим
  внутренним путям только нужные сервисы (`ServiceSecurity.serviceClients(...)`, ADR 0010), остальным — 403:
  `/internal/bookings/**` — payment-service; `/internal/seats/**`, `/internal/tickets/**`, `/internal/payments/**` —
  booking-service; `/internal/events/**` — seat-service, ticket-service, booking-service (ADR 0011).
- **Rate limiting:** Redis, token bucket.
  - `/api/auth/**` — по IP;
  - остальные `/api/**` — по IP, до проверки токена;
  - с валидным токеном — ещё и по пользователю.

  Превышение — `429 RATE_LIMITED` + `Retry-After: 1`. При недоступном Redis запросы проходят (fail-open)
  с задержкой до 0,5 с — кроме `/api/auth/**`: для него gateway включает локальный in-memory лимит с теми же
  числами (на экземпляр gateway).
- **JWKS:** ключи кэшируются. При незнакомом `kid` они перечитываются не чаще двух раз за 30 с, поэтому поток
  токенов со случайным `kid` не нагружает identity-service.
- **`/api/auth/**`** игнорирует заголовок `Authorization`: просроченный access token не мешает вызвать `/refresh`.
  Исключение — `POST /api/auth/change-password`: его токен проверяет identity-service (gateway его пропускает).
- **Ошибки без внутренних деталей:** `503 <SERVICE>_UNAVAILABLE` с фиксированным текстом (адрес и путь сервиса —
  только в логе), ошибки параметров — фиксированный текст и имя параметра в `errors`.

## Веб-сайт

- **Refresh-токен** хранится в HttpOnly cookie (`chipta_refresh`, `Secure`, `SameSite=Strict`, `Path=/api/auth`).
  JavaScript его не видит, поэтому XSS не может его украсть. Access-токен живёт только в памяти страницы.
- **Несколько вкладок.** Вкладки одного браузера могут обновить токен одновременно с одной и той же cookie.
  Повтор того же refresh-токена в течение 5 секунд (`identity.refresh-reuse-grace`) считается такой параллельной
  попыткой: выдаётся новый токен, сессия не обрывается — но не больше 2 дополнительных токенов на один старый
  (`identity.refresh-grace-max-reuses`), следующий повтор считается кражей. Повтор позже — признак кражи: вся
  семья токенов отзывается (ADR 0012).
- **CSRF.** Cookie читается только с заголовком `X-Refresh-Mode: cookie`, а такой заголовок нельзя отправить
  кросс-сайтовой формой; дополнительно действует SameSite=Strict.
- **nginx.**
  - строгий `Content-Security-Policy`: скрипты, шрифты и запросы только со своего домена;
  - `X-Frame-Options: DENY`, `nosniff`, `Referrer-Policy`, `Permissions-Policy`;
  - файлы не встраиваются как `data:`, поэтому CSP не нужно ослаблять.
- **Rate limit за nginx.** nginx записывает адрес посетителя в `X-Forwarded-For`, gateway доверяет ровно одному
  прокси (`RATE_LIMIT_TRUSTED_PROXIES=1`) и только если запрос пришёл с адреса этого прокси
  (`RATE_LIMIT_TRUSTED_PROXY_HOSTS=web,caddy`: имена контейнеров, адреса перечитываются каждые 10 с). Запрос прямо
  на порт gateway (даже с `127.0.0.1`) с поддельным `X-Forwarded-For` считается по своему TCP-адресу — обойти лимит
  или подменить IP в audit-логе своим заголовком нельзя. С профилем `tls` Caddy отправляет `/api` прямо в gateway и
  сам перезаписывает `X-Forwarded-For` адресом посетителя.
- **Первый администратор.** Создаётся из `.env` с флагом `must_change_password`: в его access token есть claim
  `pwd_change_required=true`, и пока пароль не сменён, gateway и каждый сервис пропускают только
  `POST /api/auth/change-password`, `GET /api/users/me` и остальные `/api/auth/**` (иначе `403 PASSWORD_CHANGE_REQUIRED`).
  Новый пароль должен отличаться от текущего (`PASSWORD_UNCHANGED`). Ответ входа содержит `mustChangePassword`.
  Уже существующие пользователи (миграция V3) флаг не получают.
- `REFRESH_COOKIE_SECURE=false` нужен только при доступе по HTTP не с `localhost`. В production должен быть
  HTTPS.

## Секреты

| Секрет | Где задаётся | Примечание |
|---|---|---|
| Пароли БД (`*_DB_PASSWORD`) | `.env` | у каждого сервиса свой пользователь БД |
| `BOOKING_SERVICE_CLIENT_SECRET`, `PAYMENT_SERVICE_CLIENT_SECRET`, `SEAT_SERVICE_CLIENT_SECRET`, `TICKET_SERVICE_CLIENT_SECRET` | `.env` | длинные случайные строки (`openssl rand -hex 32`); короче 32 символов или с `change-me` — сервис не стартует |
| `QR_TOKEN_SECRET` | `.env` | ключ HMAC для QR-токенов билетов, 32+ символа (`openssl rand -hex 32`); без него ticket-service не стартует; смена ключа аннулирует все выданные QR |
| `IDENTITY_ADMIN_EMAIL` / `IDENTITY_ADMIN_PASSWORD` | `.env` | создаёт первого администратора; перед созданием пароль проверяется (политика, не из списка частых, не `change-me`; иначе identity-service не стартует), после первого входа его обязательно сменить через `POST /api/auth/change-password` |
| Ключ подписи JWT | `infra/secrets/jwt-private.pem` | `./scripts/generate-jwt-key.sh`, запуск: `docker compose -f docker-compose.yml -f docker-compose.jwt-key.yml up -d`; `infra/secrets/` и `*.pem` в `.gitignore` |

`.env` никогда не коммитится. В `.env.example` — только заглушки `change-me`; сервисы с ними не стартуют
(блок `APPLICATION FAILED TO START` с именем переменной). CI заменяет их случайными значениями.

## Production-чеклист

- [ ] `SPRING_PROFILES_ACTIVE=prod` (без `dev`): Swagger выключен, JSON-логи, проверки при старте.
- [ ] Задан постоянный ключ (`docker-compose.jwt-key.yml`), файл смонтирован только в identity-service
  (профиль `prod` без него не стартует).
- [ ] Все `change-me` заменены, секреты сервисов — случайные строки длиной от 32 символов.
- [ ] Порты сервисов (8081–8086), gateway и PostgreSQL не доступны из внешней сети, наружу — только сайт `web` (за HTTPS).
- [ ] HTTPS: `docker compose --profile tls` с `CHIPTA_DOMAIN` (Caddy, Let's Encrypt, HSTS) или свой балансировщик с TLS;
  порт 3000 тогда закрыт снаружи.
- [ ] Первый вход администратора — сразу смена пароля из `.env`; пароль в `.env` после этого больше не действует.
- [ ] Метрики `:9091/actuator/prometheus` собираются только изнутри сети; алерты на рост
  `payments_needs_attention_total`, `bookings_refund_needs_attention_total`, `auth_login_locked_total`,
  `auth_refresh_token_reuse_total` и на всплеск `auth_login_failed_total`.
- [ ] Логи собираются (JSON, поля `trace.id`/`span.id`), Docker-логи ротируются (3 × 10 МБ на контейнер).
- [ ] За балансировщиком: в nginx сайта включены `set_real_ip_from <сеть балансировщика>` и
  `real_ip_header X-Forwarded-For` (пример — в `frontend/nginx/default.conf.template`).
  `RATE_LIMIT_TRUSTED_PROXIES` остаётся `1`: nginx всегда перезаписывает заголовок, а gateway доверяет только ему.
- [ ] За балансировщиком: лимит по IP настроен на `X-Forwarded-For` доверенного прокси.
- [ ] Redis доступен gateway; мониторинг ошибок `Error calling rate limiter lua` (означает работу без общего лимита;
  `/api/auth/**` тогда ограничен только локально на каждом экземпляре).
- [ ] Алерт на всплеск `login_failed` / `login_locked` и на `Refresh token reuse detected` в логах identity-service
  (или на метрики выше).
- [ ] Dependabot включён, его pull request'ы разбираются; `npm audit` в CI без high/critical.

## Как проверено

- Тесты: `IdentityIntegrationTest` (регистрация, вход, ротация и кража refresh, logout, роли, сервисный токен, JWKS,
  поддельная подпись, просроченный токен, чужие `iss`/`aud`), `RefreshTokenConcurrencyIntegrationTest`
  (20 параллельных refresh одного токена → 1 успех; в grace 3 вкладки — все успешны, 20 — кража),
  `RefreshTokenRulesIntegrationTest` (лимит grace, срок семьи 90 дней, окончание lockout), блокировка/lockout/
  audit/понижение роли/частые пароли/change-password в `IdentityIntegrationTest`, `ApiGatewayRoutingTest` (401, `X-User-*` из токена,
  6 видов плохих токенов, токены со случайным `kid` → не больше одной загрузки JWKS, `/api/auth/**` игнорирует
  токен, 429, `X-Client-Ip` от gateway, маршрут `/api/admin/audit`), `RateLimitFailOpenTest` (без Redis
  `/api/events` проходит, `/api/auth/login` ограничен локально), `LocalTokenBucketsTest`, `DownstreamErrorsTest`, тесты 401/403/«чужое = 404» в каждом сервисе,
  `ServiceTokenInterceptorTest`.
- `scripts/e2e-smoke.sh` на запущенной системе: роли, 401/403, чужие бронь/платёж/билет, подделанный `X-User-Id`,
  поддельная подпись, кража refresh token, 429 на входе.
- Вручную:
  - прямой вызов `/internal/**` на порту сервиса без токена → 401;
  - Redis остановлен → `GET /api/events` 200;
  - рестарт identity-service с новым временным ключом → сценарий проходит, сервисы сами получают новые ключи
    и токены;
  - постоянный ключ → `kid` после рестарта тот же;
  - identity-service остановлен → бронь создаётся (201) с ещё действующим сервисным токеном;
  - 15 токенов со случайным `kid` → все 401;
  - `/api/auth/refresh` с мусорным `Authorization` → 200.
