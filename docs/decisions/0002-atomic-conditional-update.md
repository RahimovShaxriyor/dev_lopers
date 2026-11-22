# 0002. Конкурентность через атомарный условный UPDATE

**Контекст.** Одно место нельзя продать двум пользователям; переходы статусов брони/платежа не должны конфликтовать.

**Решение.** Каждое изменение статуса — один `UPDATE ... WHERE <бизнес-условие>`; «0 обновлённых строк» = конфликт (409).
Дополнительно: `@Version`, CHECK-ограничения и частичные уникальные индексы
(`UNIQUE(seat_id) WHERE status IN ('PENDING','CONFIRMED')`, `UNIQUE(booking_id) WHERE status IN ('PENDING','SUCCESS')`).
Pessimistic locking (`SELECT ... FOR UPDATE`) не нужен: UPDATE сам блокирует строку на время оператора.

**Проверка.** `SeatHoldConcurrencyIntegrationTest`: 100 параллельных hold → ровно 1 успех, 99 × 409.
