# Перенос практических работ ПКА (5, 7, 8, 9, 10) в клинику

Источник требований курса — **дайджест** `cura-ddd/pka-study/01-pka-digest.md` (публичные уроки LMS), а не полные папки `05-…` / `07-…` / `10-…` из архива курса. **Эквивалентность проверке преподавателя по книжному стенду не заявляется**: предмет другой (заявки на ремонт), порты и имена метрик свои.

Ниже — что **реально есть в этом репозитории** (сверено с `application.yml`, Java и `infra/`), без обещаний о прогоне, если вы сами его не выполнили.

## Порты и процессы

| Роль | Бизнес-порт | Management (localhost only) |
| --- | --- | --- |
| BFF `gateway` (WebFlux + SCG) | **8088** | 9088 |
| `repair-service` | 8081 | 9081 |
| `notify-service` | 8082 | 9082 |
| Keycloak realm `clinic` | **8085** | — |
| Redis / Postgres / RabbitMQ | 6379 / 5432 / 5672 (+ UI 15672) | — |

UI сотрудника: `http://127.0.0.1:8088`. Issuer: `http://127.0.0.1:8085/realms/clinic`.

## Секреты и локальная среда

- В `application.yml` **нет** дефолтов для паролей и OAuth-секретов — только `${CLINIC_*}`.
- **Первый раз:** `./scripts/init-local-env.sh` создаёт gitignored `.env` (mode 600) со случайными значениями. Скрипт **отказывается перезаписывать** существующий файл (`refusing to overwrite`).
- `infra/dev-env.sh` подхватывает `.env` и требует: `CLINIC_DB_PASSWORD`, `CLINIC_GATEWAY_CLIENT_SECRET`, `CLINIC_NOTIFY_CLIENT_SECRET`, `CLINIC_DEMO_USER_PASSWORD`, `CLINIC_KEYCLOAK_ADMIN_PASSWORD`, `CLINIC_GRAFANA_ADMIN_PASSWORD`, `CLINIC_RABBITMQ_PASSWORD`.
- `infra/keycloak/render-realm.sh` → `.run/clinic-realm.json`; см. [REIMPORT.md](../infra/keycloak/REIMPORT.md) и [local-secrets-and-volumes.md](local-secrets-and-volumes.md). Пароль демо-пользователей: `grep '^CLINIC_DEMO_USER_PASSWORD=' .env` локально.
- **Том Postgres** `clinic-postgres-data` помнит пароль **первой** инициализации. Смена `CLINIC_DB_PASSWORD` в `.env` без пересоздания тома ломает подключение — либо старое значение, либо новый том (данные потеряете).
- **Keycloak:** `clinic-realm.json` импортируется при **первом** создании контейнера; правка JSON не обновляет живой realm до `--force-recreate keycloak` (том Postgres не трогать). См. `docs/lab9-keycloak-grafana.md`.

## Практическая № 5 — Gateway, BFF, Token Relay

**В коде:** Spring Cloud Gateway **WebFlux** (`gateway/.../application.yml`): маршрут `/api/repairs/**` → `repair-service`, фильтр `TokenRelay=`, `connect-timeout: 500`, `response-timeout: 4s`. `SecurityWebFilterChain` + `WebSessionServerOAuth2AuthorizedClientRepository`, OAuth2 login/client, CSRF, Redis session `clinic:gateway:session`, cookie `SESSION`. BFF-эндпоинты: `SessionController` (`/api/csrf`, `/api/me`, `/livez`, `/readyz`). Ошибки upstream на маршруте заявок → **502** JSON (`ClinicUpstreamErrorWebExceptionHandler`).

**Не книжный стенд:** realm `clinic`, не `course`; нет маршрута к каталогу книг.

## Практическая № 7 — наблюдаемость

Корреляция (`common/RequestIds`, трассировка в Tempo) — с работы 6 курса, уже в проекте.

**В коде:** Prometheus scrape management-портов (`infra/prometheus/prometheus.yml`); **Alertmanager** (`infra/alertmanager/`, `./infra/obs-up.sh`); SLO чтения заявок: recording rules и алерт `ClinicRepairReadHighErrorRatio` в `infra/prometheus/alerts.yml` (доля 5xx на GET `/api/repairs`, окно 5m); панель **Clinic repair read SLO** (`infra/grafana/dashboards/clinic-repair-read-slo.json`) — good-ratio &lt; 99,5% и p95. SLI: успешный `200` быстрее **500 ms** (`le="0.5"`). Дополнительно: `ClinicScrapeTargetDown` для `up`.

Проверка конфигов (не поднимает стенд): `./scripts/validate-observability.sh`.

## Практическая № 8 — таймауты, retry, идемпотентность

**Notify HTTP** (`NotifyRetry`, `RepairProperties`): connect 400 ms, read 800 ms, `retry-budget` 2600 ms, `retry-wait` 120 ms, `retry-reserve` 100 ms, `retry-max-wait` 1 s, jitter 0,5, **2 попытки**; повтор при 429/502/503/504 и сетевых сбоях. Цепочка: OAuth client credentials к notify **до** retry (`NotifyClient`).

**Идемпотентность создания заявки:** `Idempotency-Key` + таблица в Flyway V1 (не отдельный `POST …/idempotent` как в книге).

Toxiproxy в репозитории нет; медленный первый ответ имитирует `notify-service` (`first-delay: 1500ms`).

## Практическая № 9 — circuit breaker, bulkhead, rate limiter

**В коде:** `NotifyProtection` — порядок **limiter → bulkhead → breaker → retry** на вызове notify. Настройки `clinic.resilience.*` в `repair-service/.../application.yml` (окно 10, minimum 5, порог 50%, open 10s, half-open 2, bulkhead 4, limit 100/s).

### Чем клиника отличается от учебного «опционального чтения»

В курсе (рекомендации к книге) сбой соседа даёт **HTTP 200** с `degraded=true` и пустым списком — чтение каталога остаётся «успешным» без данных.

В клинике **согласование заявки критично**: статус `APPROVED` коммитится в Postgres, ответ API не маскируется пустым «успехом». Уведомление — **отдельный** шаг: `notificationState` `PENDING` → `SENT` через `NotificationDeliveryRelay` (scheduled), не синхронно в `transition`. Предохранители режут **исходящий** вызов notify; список заявок (`GET /api/repairs`) от этого не получает флаг `degraded` — иначе смешались бы критичное решение и необязательное письмо.

## Практическая № 10 — outbox, RabbitMQ, inbox, DLQ

**В одной транзакции с заявкой** (`RepairTransactions` + `RepairOutboxEvents`): строка в `outbox_events` (Flyway **V4**). Relay `OutboxRelay` публикует в exchange `repairs.domain.v1` с ключами `repair.created.v1` / `repair.status_changed.v1`.

**Потребитель:** `notify-service`, схема `notify`: inbox `processed_messages` (`ON CONFLICT DO NOTHING`), audit `audit_entries`, DLQ `repairs.notify.audit.dlq.v1` (см. `NotifyRabbitConfiguration`, тесты `AuditRabbitIntegrationTest`).

**Параллельно:** доставка «письма» — **асинхронный HTTP** с OAuth (`NotificationDeliveryRelay`, `NotifyClient`): после `APPROVED` в БД остаётся `PENDING`, relay меняет на `SENT` при успешном POST `/api/notifications` (идемпотентность по `Idempotency-Key` = id заявки).

Это **адаптация** паттерна работы 10 (доменные события + аудит), а не копия `book.created.v1` / `audit-service` книжного архива.

## H2

Файл `data/repair.mv.db` **сохраняется**, runtime его не открывает. Импорт только в **пустую** `clinic`: `repair-service/scripts/import-h2-to-postgres.sh` (`rehearse` / `import --confirm-target=clinic`). `./run.sh` импорт не вызывает.

## Команды проверки (нужны Java 21, Docker, `redis-cli`, `curl`, заполненный `.env`)

```bash
./scripts/init-local-env.sh          # один раз, если нет .env
./infra-up.sh                        # redis, postgres, keycloak
./infra/obs-up.sh                    # rabbitmq, prometheus, alertmanager, grafana, …
./run.sh
./mvnw test                          # часть тестов — Testcontainers (Docker)
./scripts/validate-observability.sh
```

Точечно (примеры из дерева тестов): `OutboxIntegrationTest`, `OutboxRelayIntegrationTest`, `ClinicOutboxInboxEndToEndIntegrationTest`, `NotifyProtectionTest`, `GatewayRoutesTest`, `ClinicKeycloakRealmTest`. Ручной OAuth UI — `docs/gateway-oauth-validation.md`.

**Не проверено в этой сессии:** полный ручной сценарий Grafana/алерт firing на живом трафике; эквивалентность книжным `verify-*.ps1` из LMS.