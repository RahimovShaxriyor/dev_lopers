# Примеры HTTP-запросов

Файлы `.http` открываются в IntelliJ IDEA (HTTP Client) и VS Code (расширение REST Client).
Переменная `{{gateway}}` задана в `http-client.env.json` (окружение `local`).
Выполняйте `ticket-booking-flow.http` сверху вниз: ID сохраняются между запросами.
Сначала выполните шаги `0a`–`0c` (вход администратора и пользователя): токены сохраняются в переменные.
Пароль администратора в `http-client.env.json` — значение из `.env.example`; если вы его поменяли, укажите свой
в `http-client.private.env.json` (этот файл не коммитится).
