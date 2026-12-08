# Keycloak, наблюдаемость, RabbitMQ

Файл исторически назывался «лаба 9»; по оглавлению ПКА это смесь **OAuth (3/5)**, **наблюдаемости (7)** и **messaging/outbox (10)**. Поведение сверено с кодом; карта работ — [pka-adaptation.md](pka-adaptation.md).

## Что в коде

- **gateway (8088):** WebFlux, Spring Cloud Gateway, `TokenRelay=`, `SecurityWebFilterChain`, OAuth2 login, Spring Session Redis, `SessionController` (`/api/csrf`, `/api/me`, пробы).
- **repair-service / notify-service:** OAuth2 resource server; notify — HTTP + RabbitMQ consumer (audit/inbox/DLQ).
- **Инфра:** `docker-compose.lab9.yml`, `infra/keycloak/clinic-realm.json` (render из `.env`), Prometheus, **Alertmanager**, Loki, Tempo, Grafana, RabbitMQ.

## Быстрый запуск

```bash
./scripts/init-local-env.sh   # один раз
./infra-up.sh                 # redis, postgres, keycloak :8085
./infra/obs-up.sh             # rabbitmq, prometheus, alertmanager, grafana, …
./run.sh
```

Открыть:

- UI проекта: `http://127.0.0.1:8088`
- Keycloak admin: `http://127.0.0.1:8085` (`admin` + `CLINIC_KEYCLOAK_ADMIN_PASSWORD` из `.env`)
- Grafana: `http://127.0.0.1:3000` (`admin` + `CLINIC_GRAFANA_ADMIN_PASSWORD`)
- Prometheus `9090`, Alertmanager `9093`, RabbitMQ UI `15672` (user `CLINIC_RABBITMQ_USER`)

Учебные **имена** людей в realm: `receptionist`, `lead`, `technician`, `admin`. Пароль — `CLINIC_DEMO_USER_PASSWORD` (общий для всех четырёх в отрендеренном realm).

## Grafana

- **Clinic HTTP / 5xx** — трафик и ошибки по сервисам.
- **Clinic repair read SLO** — доля «хороших» GET `/api/repairs` (&lt;500 ms, `200`) и p95; связан с `infra/prometheus/alerts.yml`.

## Postgres и Keycloak: caveats

Полный разбор: [local-secrets-and-volumes.md](local-secrets-and-volumes.md). Reimport: [infra/keycloak/REIMPORT.md](../infra/keycloak/REIMPORT.md).

- Том **`clinic-postgres-data`** хранит пароль первой инициализации. Новый случайный `.env` без правки `CLINIC_DB_PASSWORD` под том **не подстроится** (`init-local-env.sh` не перезаписывает файл — правьте вручную).
- `render-realm.sh` (в `./infra-up.sh`) подставляет секреты в `.run/clinic-realm.json`; Keycloak применяет их при **первом** import-realm или явном reimport, не при каждом `up`.
- Без сноса Postgres: согласовать `.env` с Keycloak через админку **или** осознанный reimport по REIMPORT.md.
- Throwaway-проверки: `./infra/keycloak/verify-realm-import.sh`, `./infra/verify-keycloak-realm.sh` — **не** трогают тома lab9.

## Проверка observability (без подъёма стенда)

```bash
./scripts/validate-observability.sh
```

## Остановка

```bash
./stop.sh
docker compose -f docker-compose.lab9.yml stop   # down без -v сохраняет Postgres
```

<details><summary>Исторический срез (устаревшие порты и пароли в учебных материалах)</summary>

Раньше в документации фигурировали Keycloak `:8083`, UI `:8080`, фиксированные пароли `desk123`…`admin123` и сервлетный `BearerTokenRelayInterceptor`. В текущем коде — **8085/8088** и секреты только из `.env`.

</details>