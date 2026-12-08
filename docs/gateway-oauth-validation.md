# Проверка OAuth BFF после сборки всех сервисов

## Подготовка

```bash
./scripts/init-local-env.sh    # если ещё нет .env
./infra-up.sh
./run.sh
```

Проверка realm без затрагивания существующего Keycloak: `./infra/verify-keycloak-realm.sh` (временный контейнер, затем удаляется). JUnit: `ClinicKeycloakRealmTest` (Testcontainers, нужен Docker).

Пароль демо-пользователей — значение `CLINIC_DEMO_USER_PASSWORD` из `.env` (подставляется в realm через `render-realm.sh`). Секреты в git не кладут.

## Ожидаемый контракт

| Параметр | Значение |
|----------|----------|
| Issuer | `http://127.0.0.1:8085/realms/clinic` |
| Gateway (UI) | **8088**, OIDC client `clinic-gateway`, SCG `TokenRelay=` → repair |
| Repair | 8081, audience `repair-service` в user access token |
| Notify | 8082, client `clinic-notify` + роль `NOTIFY_CALLER`, audience `notify-service` |
| Redis session | cookie `SESSION` (id), токены в Redis namespace `clinic:gateway:session` |
| Postgres | `127.0.0.1:5432`, БД/пользователь `clinic`, пароль `CLINIC_DB_PASSWORD` |

Роль `NOTIFY_CALLER` — service account `clinic-notify` в `clinic-realm.json` (после render). Людям не выдаётся.

## UI (ручная проверка)

Пароль не документируется в markdown — только в вашем `.env`:

```bash
grep '^CLINIC_DEMO_USER_PASSWORD=' .env
```

1. Откройте `http://127.0.0.1:8088` (Spring Cloud Gateway + статика BFF).
2. «Войти» / редирект на `http://127.0.0.1:8085` (Keycloak).
3. Логин `receptionist`, пароль из строки выше.
3. Список заявок загружается (Bearer из сессии, не из JS).
4. DevTools: cookie `SESSION`, нет access token в localStorage.
5. Выход: `POST /api/logout` с CSRF.

## API

- `GET /api/repairs` без cookie → `401` JSON.
- `GET /api/csrf` → токен; изменяющий `POST` без CSRF → `403`.
- Остановленный repair-service → **502** на маршруте заявок (SCG).

## Переменные окружения

См. `.env.example` и `infra/dev-env.sh`. Обязательные: `CLINIC_DB_PASSWORD`, `CLINIC_GATEWAY_CLIENT_SECRET`, `CLINIC_NOTIFY_CLIENT_SECRET`, `CLINIC_DEMO_USER_PASSWORD`, `CLINIC_KEYCLOAK_ADMIN_PASSWORD`, `CLINIC_GRAFANA_ADMIN_PASSWORD`, `CLINIC_RABBITMQ_PASSWORD`.

## Realm

После правки `infra/keycloak/clinic-realm.json` живой Keycloak не обновится сам — см. `docs/lab9-keycloak-grafana.md`. User token к заявкам должен содержать audience `repair-service` (mapper на `clinic-gateway`).