# 0005. Общий технический модуль `common`

**Контекст.** Обработчик ошибок, иерархия исключений, `Clock`, разбор ошибок соседних сервисов и создание `RestClient`
были скопированы в 5 сервисов (нарушение DRY). На этапе 2 то же произошло бы с кодом безопасности.

**Решение.** Модуль `common` (обычный jar, не приложение) содержит только технический код без бизнес-логики:
`ApiException` и наследники, `GlobalExceptionHandler`, `ClockConfig`, `DownstreamErrors`, `RemoteProblem`, `RestClients`.
Подключается через Spring Boot auto-configuration (`CommonWebAutoConfiguration`), поэтому сервисам не нужен component scan.
api-gateway (WebFlux) модуль не использует.

**Последствия.** Изменение `common` пересобирает все сервисы (они в одном монорепозитории и версии, это приемлемо).
Бизнес-классы и DTO в `common` класть запрещено — сервисы общаются только по HTTP/событиям.

Обработчик ошибок подключается через auto-configuration, а не component scan. Если появятся slice-тесты
(`@WebMvcTest`), на них нужно добавить `@ImportAutoConfiguration(CommonWebAutoConfiguration.class)`, иначе
тест увидит стандартный формат ошибок Spring. Свой бин `Clock` в сервисе или тесте заменяет общий (`@ConditionalOnMissingBean`).
