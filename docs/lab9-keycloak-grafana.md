# Лаба 9: Keycloak + Grafana

Этот вариант закрывает то, что раньше было упрощено:

- вход сотрудников теперь идёт через Keycloak, а не через список пользователей в `SecurityConfig`;
- Grafana получает метрики всех трёх сервисов через Prometheus и показывает 5xx, общий трафик и задержки;
- те же журналы уходят в Loki, трассы с тем же `trace` — в Tempo.

## Что поменялось в коде

- `gateway`:
  - вход — OAuth2 Authorization Code (`/oauth2/authorization/keycloak`), пароль только на Keycloak;
  - Spring Session в Redis, в браузере cookie `SESSION` (идентификатор сессии; access token в Redis, не в JS);
  - Bearer к `repair-service` подставляет `BearerTokenRelayInterceptor`, не контроллер.
- `repair-service` и `notify-service` — OAuth2 resource server: JWT Keycloak с проверкой `issuer-uri` и `audiences`; машинный вызов в notify — client credentials клиента `clinic-notify` и роль `NOTIFY_CALLER`.
- `repair-service` хранит заявки в **PostgreSQL** (`127.0.0.1:5432`, БД `clinic`).
- добавлена инфраструктура:
  - `docker-compose.lab9.yml`
  - `infra/keycloak/clinic-realm.json`
  - `infra/prometheus/prometheus.yml`
  - `infra/loki/loki.yaml`, `infra/tempo/tempo.yaml`, `infra/alloy/config.alloy`
  - `infra/grafana/...` (Prometheus, Loki, Tempo и две доски)

## Быстрый запуск

1) Подними Redis, Postgres и Keycloak (том Postgres **не** удаляется):

```bash
./infra-up.sh   # Postgres: clinic/clinic, пароль default clinic (см. CLINIC_DB_PASSWORD)
```

2) Подними стек наблюдаемости (опционально, можно вместе с шагом 1):

```bash
docker compose -f docker-compose.lab9.yml up -d prometheus loki tempo alloy grafana
```

3) Запусти три приложения (нужен Redis на `:6379`):

```bash
export CLINIC_GATEWAY_CLIENT_SECRET=clinic-gateway-secret
./run.sh
```

4) Открой:

- Keycloak admin: `http://127.0.0.1:8083` (`admin` / `admin`)
- UI проекта: `http://127.0.0.1:8080`
- Prometheus: `http://127.0.0.1:9090`
- Loki: `http://127.0.0.1:3100`
- Tempo: `http://127.0.0.1:3200`
- приём трасс от программ: `http://127.0.0.1:4318/v1/traces`
- Grafana: `http://127.0.0.1:3000` (`admin` / `admin`)

## Учебные пользователи (в Keycloak realm `clinic`)

- `receptionist` / `desk123` — роль `RECEPTIONIST`
- `lead` / `lead123` — роль `LEAD`
- `technician` / `tech123` — роль `TECHNICIAN`
- `admin` / `admin123` — роль `ADMIN`

## Что смотреть в Grafana

Готовый дашборд: **Clinic HTTP / 5xx**.

Он показывает:

- `HTTP RPS by status class` — поток запросов по кодам;
- `5xx RPS` — суммарный поток ошибок 5xx;
- `5xx by service` — где именно падает;
- `Top request paths by volume` — самые частые маршруты;
- `95th percentile latency by service` — p95 задержки.

## Журналы и трассы

Согласуй заявку. В терминале `./run.sh` в строке будет `trace=` и 32 символа. Это один номер на двери, в заявках и в письмах.

В Grafana:

- доска **Clinic logs / Loki** — те же строки журнала;
- Explore → Tempo → вставь этот `trace`. Внутри видны куски пути: дверь, заявки, письмо;
- у трассы есть переход в Loki по тому же номеру. Метрики по-прежнему на доске **Clinic HTTP / 5xx**.

Alloy читает файлы `.run/*.log` и отправляет их в Loki. Если стенд подняли раньше, чем `./run.sh`, Alloy подхватит файлы, когда они появятся.

## Как искусственно получить 5xx для демонстрации

Останови `repair-service` (или убей процесс), затем отправь любой запрос в UI на действие по заявке.
Дверь отдаст 502, и это появится на графике 5xx.

## Realm Keycloak

Файл `infra/keycloak/clinic-realm.json` импортируется при **первом** старте контейнера Keycloak. Если контейнер уже поднял realm `clinic`, правка JSON сама не перезапишет клиентов и роли.

- Проверить контракт без трогания рабочего Keycloak: `./infra/verify-keycloak-realm.sh` (временный контейнер на `:18083`).
- JUnit: `gateway/.../ClinicKeycloakRealmTest` (Testcontainers).

Чтобы подхватить изменённый JSON, пересоздайте только сервис Keycloak (`docker compose -f docker-compose.lab9.yml up -d --force-recreate keycloak`). **Не** удаляйте том Postgres `clinic-postgres-data` ради обновления realm.

Локальные demo-secret — `infra/dev-env.sh` и realm (учебный стенд). Боевые значения только через `CLINIC_GATEWAY_CLIENT_SECRET` / `CLINIC_NOTIFY_CLIENT_SECRET`; файлы `.env` в git не кладут.

## Остановка стенда

```bash
./stop.sh
docker compose -f docker-compose.lab9.yml stop    # или down без -v, если нужны те же данные Postgres
```
