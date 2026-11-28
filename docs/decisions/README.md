# Архитектурные решения (ADR)

Каждое значимое решение — отдельный файл `NNNN-название.md`: контекст, решение, последствия.
Решения не удаляются: если решение меняется, создаётся новый ADR со ссылкой на старый (статус «Заменено»).

| № | Решение | Статус |
|---|---|---|
| [0001](0001-booking-orchestrator-sync-rest.md) | booking-service — оркестратор, синхронный REST | Принято (будет дополнено событиями, этап 3) |
| [0002](0002-atomic-conditional-update.md) | Конкурентность через атомарный условный UPDATE | Принято |
| [0003](0003-money-as-long-minor-units.md) | Деньги — `long` в тийинах | Принято |
| [0004](0004-hold-grace-period.md) | Grace-период после истечения hold/брони | Принято |
| [0005](0005-common-module.md) | Общий технический модуль `common` | Принято |
| [0006](0006-identity-service-jwt.md) | Собственный identity-service, JWT RS256 + JWKS | Принято, реализовано (этап 2) |
| [0007](0007-rate-limiting-redis.md) | Rate limiting в gateway через Redis | Принято, реализовано (этап 2) |
| [0008](0008-security-implementation.md) | Детали безопасности: сервисные токены, ключи, ротация refresh, правила доступа | Принято |
| [0009](0009-web-frontend.md) | Веб-сайт: дизайн Immersive, тот же домен через nginx, refresh-токен в HttpOnly cookie | Принято |
| [0010](0010-payment-reliability.md) | Надёжность оплаты: двухфазный старт, сверка PENDING, REFUND_PENDING, back-off, allow-list `/internal/**` | Принято (этап 3 аудита) |
| [0011](0011-refunds-and-event-cancellation.md) | Возврат брони, отмена мероприятия без брокера (опрос event-service), лимит 10 неоплаченных мест | Принято (этап 4 аудита) |
| [0012](0012-identity-hardening.md) | Защита аккаунтов: блокировка, lockout по e-mail, fallback-лимит `/api/auth`, audit log, grace refresh ≤2, семья ≤90 дней, частые пароли, change-password, ошибки без внутренних адресов | Принято (этап 5 аудита) |
