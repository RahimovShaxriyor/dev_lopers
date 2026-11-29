# Чеклист релиза

Перед выкладкой на настоящий сервер. Подробности по безопасности — [security.md](security.md#production-чеклист),
как проверить систему руками — [testing.md](testing.md).

## Конфигурация

- [ ] `SPRING_PROFILES_ACTIVE=prod` в `.env` (не `dev`): Swagger выключен, JSON-логи, проверки при старте.
- [ ] Все значения `change-me…` в `.env` заменены случайными строками (`openssl rand -hex 32`), секреты сервисов и
      `QR_TOKEN_SECRET` — 32+ символа. `.env` не попадает в git и в бэкапы с открытым доступом.
- [ ] Постоянный ключ подписи токенов: `./scripts/generate-jwt-key.sh`, запуск всегда с
      `-f docker-compose.yml -f docker-compose.jwt-key.yml`. Без него каждый рестарт identity-service выходит из
      всех сессий (временный ключ), а профиль `prod` вообще не стартует. Файл `infra/secrets/jwt-private.pem`
      сохранить в надёжном месте: его потеря = все пользователи заново входят.
- [ ] HTTPS: `--profile tls`, `CHIPTA_DOMAIN=<домен>`, `CHIPTA_HSTS=max-age=31536000; includeSubDomains`,
      DNS домена указывает на сервер, открыты только 80/443. Порт 3000 и gateway (`127.0.0.1`) снаружи закрыты.
- [ ] Лимиты `RATE_LIMIT_*` и `BOOKING_HOLD_DURATION` проверены под ожидаемую нагрузку.

Команда запуска на сервере:

```bash
docker compose -f docker-compose.yml -f docker-compose.jwt-key.yml --profile tls up -d --build --wait
```

## Данные

- [ ] Демо-афиша выключена: в `prod` сид `db/seed` не загружается (профиль `prod` с ним не стартует). Проверить:
      `GET /api/events` на чистой базе — пусто.
- [ ] **Демо-события используют имена реальных артистов** (решение A2, тег `demo`) и стоковые фото — на проде их быть
      не должно. Если база переносится с тестового стенда, отменить/удалить события с тегом `demo` и тестовые
      («Smoke Test Concert», «E2E Concert», «Resilience Check» — `./scripts/cleanup-test-events.sh`).
- [ ] Ручные остатки прошлых проверок на тестовом стенде («Owner check», «Stage3 check», «Curl refund», «Jazz Night»
      с тестовым организатором) — отменить перед показом.

## Администратор и доступы

- [ ] Первый вход администратора сразу на сайте: обязательная смена пароля из `.env` (до неё всё, кроме
      `/api/users/me` и смены пароля, отвечает `403 PASSWORD_CHANGE_REQUIRED`). Новый пароль — в менеджер паролей.
- [ ] Организаторам роль `ORGANIZER` выдаёт только администратор (`PUT /api/users/{id}/roles`).

## Эксплуатация

- [ ] Бэкап: `./scripts/backup-db.sh` по расписанию (cron, например раз в сутки), копия `backups/` — на другой
      машине/хранилище. Восстановление проверено хотя бы раз: `./scripts/restore-db.sh <сервис> <файл>`.
- [ ] Логи: `docker compose logs`, ротация 3 × 10 МБ на контейнер; при возможности — сбор в внешнее хранилище.
- [ ] Метрики `:9091/actuator/prometheus` (только внутри сети compose) и алерты:
      `payments_needs_attention_total`, `bookings_refund_needs_attention_total`, `auth_login_locked_total`,
      `auth_refresh_token_reuse_total`, всплеск `auth_login_failed_total`.
- [ ] Перед выкладкой на тестовом стенде зелёные: `./mvnw clean verify`, `./scripts/e2e-smoke.sh`,
      `node frontend/scripts/e2e.mjs`, `./scripts/resilience-check.sh` (отчёт — [resilience-report.md](resilience-report.md)).

## Известные ограничения (не блокируют тестовый запуск, но важны для настоящих продаж)

- Нет SMTP: нет «забыли пароль», нет подтверждения e-mail; регистрация на занятый e-mail отвечает
  `409 EMAIL_ALREADY_REGISTERED` (по нему можно перебирать e-mail).
- Платёжный провайдер — mock (`tok_success` / `tok_fail`), реальной интеграции (Payme/Click/Uzum) нет.
- Access token нельзя отозвать мгновенно (живёт до 15 мин после выхода/блокировки); прогрессивного lockout нет.
- Нет circuit breaker и короткого таймаута для GET: при «зависшем» (а не остановленном) сервисе запрос ждёт до
  таймаута маршрута (20 с, оплата 40 с, возврат 50 с).
- Список мест, сводка мест, новая бронь и оплата зависят от event-service: пока он недоступен, они отвечают 503
  (проверка QR обычно продолжает работать — владелец события в кэше ticket-service)
  (см. [resilience-report.md](resilience-report.md)).
- Простой identity-service дольше ~4 минут останавливает межсервисные вызовы (сервисный токен живёт 5 мин):
  места, бронь и оплата отвечают 503 до его возвращения. При отказе только postgres-seat бронь отвечает 503 за ~10 с.
- Gateway, nginx сайта и Redis — по одному экземпляру; падение gateway = недоступно всё API.
- Трассы и метрики никуда не экспортируются (нет Prometheus/Grafana/Jaeger в compose).
- Перевыпуск QR одного билета не реализован.
