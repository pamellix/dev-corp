# Заявки на ремонт в клинике

Учебный проект для курса «Проектирование корпоративных приложений». Код уже написан.

**Пособие (одно чтение):** [docs/guide.md](docs/guide.md)

**Краткий запуск в браузере:** [docs/instruction.html](docs/instruction.html)

**OAuth/BFF и проверка входа:** [docs/gateway-oauth-validation.md](docs/gateway-oauth-validation.md)

**Лаба 9 (Keycloak + Grafana):** [docs/lab9-keycloak-grafana.md](docs/lab9-keycloak-grafana.md)

## Запуск на своём компьютере

Нужны: Java 21, Docker (Redis, Postgres, Keycloak), `redis-cli`, `curl`.

Postgres по умолчанию: хост `127.0.0.1:5432`, БД и пользователь `clinic`, пароль `clinic` (`repair-service/.../application.yml`, `docker-compose.lab9.yml`, скрипт импорта). Другой пароль — только через `export CLINIC_DB_PASSWORD=…` **до** `./infra-up.sh` и `./run.sh` (и импорта); том Postgres помнит пароль первой инициализации. Локальные demo-secret OAuth и пароль Postgres по умолчанию — `infra/dev-env.sh` (override через `CLINIC_*`); не коммитьте `.env` и боевые секреты. В yaml/realm лежат только учебные плейсхолдеры для стенда.

```bash
export CLINIC_GATEWAY_CLIENT_SECRET=clinic-gateway-secret   # при необходимости
export CLINIC_NOTIFY_CLIENT_SECRET=clinic-notify-secret

./infra-up.sh          # Redis :6379, Postgres :5432, Keycloak :8083 (без удаления volumes)
./run.sh               # три Spring Boot-процесса; H2 не импортирует автоматически
```

- UI: http://127.0.0.1:8080 — вход только через Keycloak; пароль вводится на форме Keycloak, не в API двери.
- Остановка приложений: `./stop.sh`
- Полный стек наблюдаемости (опционально): `docker compose -f docker-compose.lab9.yml up -d`, остановка вместе с `./stop.sh` — см. lab9.

### Перенос старых заявок из H2 (вручную)

Исходный H2 (`data/repair`, файл `data/repair.mv.db`) **только читается**, не удаляется. `./run.sh` **не** запускает импорт.

1. **Репетиция** (безопасно): `./repair-service/scripts/import-h2-to-postgres.sh rehearse` — временный Postgres на `:55432`, БД `clinic_h2_migrate`; в конце `REHEARSAL_OK`; повторный прогон на том же throwaway-контейнере должен отказать.
2. **Рабочая БД `clinic`** — только если в `repair_request` ещё **нет строк** (импорт **до** первого старта `repair-service`, иначе `DemoDataSeeder` заполнит Postgres и импорт откажет):

```bash
./stop.sh
./infra-up.sh
./repair-service/scripts/import-h2-to-postgres.sh import --confirm-target=clinic
./run.sh
```

`--confirm-target` обязан совпадать с `CLINIC_PG_DB` (default `clinic`). При ненулевом `repair_request` migrator выдаёт `refusing to overwrite` и не пишет данные. Подробнее: `docs/guide.md`, класс `RepairH2ToPostgresMigration`.

Тесты: `./mvnw test` (часть тестов Keycloak требует Docker).