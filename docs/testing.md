# Тестирование

## Как запускать

```bash
./mvnw clean verify                       # все модули: unit + integration (нужен Docker)
./mvnw -pl seat-service -am verify        # один сервис (флаг -am собирает и модуль common)
docker compose up -d --build --wait && ./scripts/e2e-smoke.sh   # сквозной сценарий
```

## Что покрыто (68 тестов, проверено 2026-11-22)

| Модуль | Тесты | Что проверяют |
|---|---|---|
| api-gateway | `ApiGatewayRoutingTest` (6) | маршрутизация, проброс ошибок, 503/404 в едином формате, `/internal/**` закрыт |
| event-service | `EventControllerIntegrationTest` (6), `EventServiceTest` (3) | CRUD, финальные статусы, валидация, пагинация |
| seat-service | `SeatControllerIntegrationTest` (10), `SeatHoldConcurrencyIntegrationTest` (1), `SeatServiceTest` (4) | hold/sell/release, grace, **100 параллельных hold → 1 успех** |
| booking-service | `BookingIntegrationTest` (9), `BookingServiceTest` (3), `BookingConfirmationServiceTest` (4) | жизненный цикл, владелец, истечение, потеря места, повторы |
| payment-service | `PaymentIntegrationTest` (13), `MockPaymentProviderTest` (2) | идемпотентность, параллельные запросы с одним ключом, возврат, retry-job |
| ticket-service | `TicketControllerIntegrationTest` (5), `QrTokenGeneratorTest` (1), `TicketMapperTest` (1) | идемпотентный выпуск, QR-токен, проверка |

Integration-тесты используют настоящий PostgreSQL 17 (Testcontainers); соседние сервисы заменяются Mockito-моками.
`scripts/e2e-smoke.sh` проверяет весь сценарий через gateway на запущенной системе, включая 10 одновременных броней.

## Правила

- Падающий тест не отключается — исправляется код или тест с объяснением.
- Каждое новое бизнес-правило — тест на правило и на граничный случай.
- Конкурентные сценарии проверяются потоками с общим стартом (`CountDownLatch`) на реальной БД.
