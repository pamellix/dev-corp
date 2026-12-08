# Секреты, тома и восстановление без потери данных

Сверено с `scripts/init-local-env.sh`, `infra/dev-env.sh`, `infra/keycloak/render-realm.sh`, `infra/keycloak/REIMPORT.md`, `docker-compose.lab9.yml`.

## Где лежат пароли

| Что | Где |
| --- | --- |
| Случайные секреты стенда | gitignored `.env` в корне репозитория |
| Шаблон имён переменных | `.env.example` (значения пустые) |
| Отрендеренный realm для импорта | gitignored `.run/clinic-realm.json` (после `render-realm.sh`) |

`./scripts/init-local-env.sh` **один раз** создаёт `.env` (mode `600`) с случайными `CLINIC_*`. Повторный запуск: `refusing to overwrite` — это норма, скрипт **не** подставляет значения из export и **не** затирает ваш файл.

Узнать пароль демо-пользователей **только на своей машине** (не отправлять в чат и не коммитить):

```bash
grep '^CLINIC_DEMO_USER_PASSWORD=' .env
grep '^CLINIC_KEYCLOAK_ADMIN_PASSWORD=' .env
```

Один и тот же `CLINIC_DEMO_USER_PASSWORD` попадает в realm для `receptionist`, `lead`, `technician`, `admin` после `infra/keycloak/render-realm.sh` (вызывается из `./infra-up.sh`).

## Порядок первого запуска

```bash
./scripts/init-local-env.sh
./infra-up.sh          # render realm → compose redis/postgres/keycloak
./infra/obs-up.sh      # при необходимости RabbitMQ и observability
./run.sh
```

Браузер: http://127.0.0.1:8088 → редирект на Keycloak (:8085) → логин `receptionist` и пароль из `.env`.

## Уже есть том Postgres или старый Keycloak

**Не удаляйте тома как первый шаг.** Удаление `clinic-postgres-data` или пересоздание Keycloak без плана = потеря заявок и рассинхрон секретов.

### Postgres (`clinic-postgres-data`)

- Пароль зашит при **первом** `docker compose up` для Postgres.
- Если `.env` перегенерировали, а том старый: верните в `.env` **тот** `CLINIC_DB_PASSWORD`, которым том был создан (вручную отредактируйте `.env`; `init-local-env.sh` не перезапишет).
- Если пароль тома неизвестен: только осознанное пересоздание тома (данные пропадут) или восстановление из бэкапа — вне скриптов репозитория.

### Keycloak

- `render-realm.sh` обновляет только файл `.run/clinic-realm.json`.
- Keycloak применяет client secret и пароли пользователей при **первом** импорте на пустое хранилище или при **явном** reimport.
- Смена `.env` **сама** не обновляет уже работающий realm. Варианты без сноса тома Postgres:
  1. В админке Keycloak (:8085) выставить секреты клиентов `clinic-gateway` / `clinic-notify` и пароли пользователей в соответствии с текущим `.env`.
  2. Reimport realm по [REIMPORT.md](../infra/keycloak/REIMPORT.md) — **предупреждение:** сбросит состояние Keycloak в контейнере; заявки в Postgres не трогает, но OAuth перестанет работать, пока `.env`, realm и Keycloak не согласованы.

Проверка цепочки render→import **без** lab-томов: `./infra/keycloak/verify-realm-import.sh` (throwaway контейнер на случайном порту).

## Импорт H2 → Postgres

Скрипт читает `CLINIC_DB_PASSWORD` из окружения. Для рабочей БД в Docker пароль **должен совпадать** с томом — подхватите `.env` до импорта:

```bash
./stop.sh
# shellcheck: source relative to repo root
set -a && source .env && set +a
./infra-up.sh
./repair-service/scripts/import-h2-to-postgres.sh import --confirm-target=clinic
./run.sh
```

(Эквивалент: любой способ export переменных из `.env`, например через `infra/dev-env.sh` после того как файл существует.)

Порядок: **пустая** `repair_request` → импорт → первый `./run.sh`. Fallback `clinic` в справке скрипта — только для throwaway `rehearse`; на существующий том с случайным паролем не опирайтесь.

## Курс ПКА vs этот репозиторий

Требования сверяйте с дайджестом `cura-ddd/pka-study/01-pka-digest.md`, не с полным выгрузочным стендом LMS. Эквивалентность официальной проверке курса не заявляется.