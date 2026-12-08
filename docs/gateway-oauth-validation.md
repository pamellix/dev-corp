# Проверка OAuth BFF после сборки всех сервисов

## Подготовка

```bash
export CLINIC_GATEWAY_CLIENT_SECRET=clinic-gateway-secret
# export CLINIC_DB_PASSWORD=clinic   # default; задайте, если том Postgres создан с другим паролем
./infra-up.sh
./run.sh
```

Проверка realm без затрагивания существующего Keycloak: `./infra/verify-keycloak-realm.sh` (контейнер на `:18083`, затем удаляется). JUnit: `ClinicKeycloakRealmTest` (Testcontainers, нужен Docker).

## Ожидаемый контракт

| Параметр | Значение |
|----------|----------|
| Issuer | `http://127.0.0.1:8083/realms/clinic` |
| Gateway | `8080`, OIDC client `clinic-gateway` |
| Repair | `8081`, audience `repair-service` в user access token |
| Notify | `8082`, service client `clinic-notify` + роль `NOTIFY_CALLER`, audience `notify-service` |
| Redis session | cookie `SESSION` (только id), токены в Redis |
| Postgres | `127.0.0.1:5432`, БД/пользователь `clinic`, пароль `CLINIC_DB_PASSWORD` |

Роль `NOTIFY_CALLER` назначается service account `clinic-notify` при импорте realm (`service-account-clinic-notify` в `clinic-realm.json`). Обычным пользователям эта роль не выдаётся.

## UI (ручная проверка)

1. Откройте `http://127.0.0.1:8080` → «Войти через Keycloak».
2. На форме Keycloak войдите как `receptionist` / `desk123`.
3. Убедитесь, что список заявок загружается (Bearer уходит из сессии, не из JS).
4. В DevTools → Application: cookie `SESSION`, нет access token в localStorage.
5. «Выйти» → `POST /api/logout` с CSRF → снова экран входа.

## API

- `GET /api/repairs` без cookie → `401` JSON.
- `GET /api/csrf` → токен; `POST` без CSRF → `403`.
- Остановленный repair-service → `502` с прежним текстом.

## Переменные окружения (учебные значения по умолчанию)

| Переменная | Назначение |
|------------|------------|
| `CLINIC_DB_PASSWORD` | Postgres user `clinic`; default `clinic` (compose, `application.yml`, import script). Override единым значением для Docker и приложений |
| `CLINIC_GATEWAY_CLIENT_SECRET` | OIDC client `clinic-gateway` |
| `CLINIC_NOTIFY_CLIENT_SECRET` | client credentials `clinic-notify` |
| `CLINIC_REDIS_HOST` / `CLINIC_REDIS_PORT` | сессия двери (default `127.0.0.1:6379`) |

## Realm

После правки `infra/keycloak/clinic-realm.json` рабочий Keycloak не обновится сам — см. раздел «Realm Keycloak» в `docs/lab9-keycloak-grafana.md`. User token к заявкам должен содержать audience `repair-service` (mapper на `clinic-gateway`).