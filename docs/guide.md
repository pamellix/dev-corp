# Заявки на ремонт: как устроена система

Это пособие для одного чтения. Код уже написан. Ваша задача — открыть указанные файлы и своими словами рассказать, зачем каждый кусок.

Курс: «Проектирование корпоративных приложений», https://lms.ctutp.ru/lms/courses/3clnvjvlns. Требования сверяйте с дайджестом `cura-ddd/pka-study/01-pka-digest.md`, а не с полными папками `05-…`/`10-…` книжного стенда — **точное совпадение с проверкой LMS не обещается**. Карта переноса работ 5, 7, 8, 9, 10 по фактическому коду: [pka-adaptation.md](pka-adaptation.md).

## Одно предложение

Сеть клиник ведёт заявки на ремонт оборудования. Регистратор подаёт заявку, руководитель согласует, мастер меняет статус, администратор может отменить. Работают три отдельные программы. Они переговариваются по сети. База есть только у той программы, которая хранит заявки.

## Как запустить

Откройте терминал в корне репозитория. Нужны Java 21, Docker, `redis-cli`, `curl`.

Секреты задаются через `.env` (см. `./scripts/init-local-env.sh` — **не перезаписывает** существующий файл). `infra/dev-env.sh` подхватывает `.env` перед `infra-up.sh` и `run.sh`. Postgres: `127.0.0.1:5432`, БД/пользователь `clinic`, пароль `CLINIC_DB_PASSWORD`. Том Docker **помнит** пароль первой инициализации.

```bash
./scripts/init-local-env.sh   # один раз, если нет .env
./infra-up.sh                 # Redis :6379, Postgres :5432, Keycloak :8085
./infra/obs-up.sh             # RabbitMQ + observability (для метрик/алертов/outbox)
./run.sh                      # импорт H2 не вызывается
```

`run.sh` ждёт `:8082/livez`, `:8081/readyz`, `:8088/livez`. Остановка Java: `./stop.sh`.

Вход сотрудника: `http://127.0.0.1:8088` → Keycloak на `:8085`. **Пароль не передаётся в API двери** — только на форме Keycloak. Имена в realm `clinic`: `receptionist`, `lead`, `technician`, `admin`; общий пароль из `CLINIC_DEMO_USER_PASSWORD` в `.env` (после `render-realm.sh`, не коммитьте).

Служебная роль `NOTIFY_CALLER` — у service account `clinic-notify`, не у людей.

Журналы: `.run/gateway.log`, `.run/repair.log`, `.run/notify.log`.

Заявки хранит **PostgreSQL** в Docker (том `clinic-postgres-data`). Старый H2 `data/repair.mv.db` **сохраняется**; приложения его не открывают.

### Импорт H2 → Postgres (если нужны старые строки)

Скрипт: `repair-service/scripts/import-h2-to-postgres.sh`. Логика: `RepairH2ToPostgresMigration` (read-only H2 → Flyway V1–V3 на цели → копирование таблиц → сверка счётчиков).

| Режим | Команда | Куда |
| --- | --- | --- |
| Репетиция | `…/import-h2-to-postgres.sh rehearse` | Throwaway Postgres `:55432`, БД `clinic_h2_migrate`; успех — `REHEARSAL_OK` |
| Импорт | `…/import-h2-to-postgres.sh import --confirm-target=clinic` | `CLINIC_PG_*` (default `127.0.0.1:5432/clinic`); успех — `IMPORT_OK` |

Безопасный порядок для **пустой** рабочей БД `clinic`: `./stop.sh` → `source infra/dev-env.sh` (пароль = том Postgres) → `./infra-up.sh` → **импорт до первого `repair-service`** → `./run.sh`. См. [local-secrets-and-volumes.md](local-secrets-and-volumes.md). Если `repair-service` уже стартовал и `repair_request` не пуст (в т.ч. после `DemoDataSeeder`), импорт **отказывается** (`target already contains repair_request rows`) — это не «живая» миграция и не перезапись. Повторный `import` в ту же БД с данными тоже откажет. `./run.sh` импорт не вызывает.

Переменные: `CLINIC_H2_FILE` (prefix, default `data/repair`), `CLINIC_DB_PASSWORD`, `CLINIC_PG_HOST/PORT/DB/USER`.

**Сказать преподавателю:** «Пароль Postgres в `.env`; том помнит первую инициализацию. H2 — отдельный импорт в пустую `clinic` до сидера.»

## Пять частей

Сотрудник говорит только с дверью. Дверь не хранит заявки. Заявки хранит второй процесс. Третий только принимает уведомление «заявку согласовали».

```text
сотрудник
   │  http://127.0.0.1:8088
   ▼
дверь (gateway, WebFlux SCG) ──Redis──► сессия, cookie SESSION, фильтр TokenRelay=
   │  http://127.0.0.1:8081   Bearer JWT из сессии
   ▼
заявки (repair-service) ──Postgres──► outbox_events + заявки
   │  RabbitMQ repairs.domain.v1          асинхронный relay OutboxRelay
   ▼                                      ▼
уведомления (notify-service) ◄── audit/inbox в Postgres (схема notify)
   ▲
   └── HTTP POST (OAuth client credentials), relay PENDING→SENT
```

Порт — номер двери на компьютере. `127.0.0.1` значит «только этот компьютер».

| Часть | Порт | Класс, с которого она стартует | Зачем |
| --- | --- | --- | --- |
| Дверь | 8088 | `gateway/.../GatewayApplication.java` | BFF: OAuth, Redis, SCG `TokenRelay=` к `/api/repairs/**` |
| Заявки | 8081 | `repair-service/.../RepairApplication.java` | Владелец заявок, outbox, retry/защита notify |
| Уведомления | 8082 | `notify-service/.../NotifyApplication.java` | HTTP-письма + audit-потребитель RabbitMQ |

Служебные адреса для проверки «процесс жив» и «процесс готов принимать работу»:

- дверь: `http://127.0.0.1:8088/livez` и `http://127.0.0.1:8088/readyz` (readiness смотрит Redis)
- заявки: `http://127.0.0.1:8081/livez` и `http://127.0.0.1:8081/readyz` (готовность делает `SELECT 1` к базе)
- уведомления: `http://127.0.0.1:8082/livez`

Готовность двери не смотрит на заявки. Это в `gateway/.../SessionController.java` и `repair-service/.../ProbeController.java`.

**Сказать преподавателю:** «Три процесса, не один большой. Так видно настоящий сетевой вызов, общий номер запроса и таймаут. База только у сервиса заявок.»

## Как одна заявка проходит систему

Статусы и русские названия — перечисление в `repair-service/src/main/java/ru/clinic/repairs/repair/domain/RepairStatus.java`.

| Код | По-русски | Кто ставит |
| --- | --- | --- |
| `SUBMITTED` | Ждёт решения руководителя | регистратор, в момент создания |
| `APPROVED` | Согласована, ждёт мастера | руководитель |
| `REJECTED` | Отклонена | руководитель, нужен комментарий |
| `IN_PROGRESS` | Мастер чинит | мастер |
| `DONE` | Готово | мастер |
| `CANCELLED` | Отменена | администратор, нужен комментарий |

Разрешённые шаги записаны в `repair-service/src/main/java/ru/clinic/repairs/repair/domain/RepairWorkflow.java`. Из «ждёт решения» нельзя сразу прыгнуть в «готово».

Путь, который нужно уметь рассказать:

1. Регистратор открывает дверь и уходит на Keycloak (Authorization Code). Токены попадают в Redis; браузер видит cookie `SESSION` и CSRF. Вход и роли: `gateway/.../SecurityConfig.java` (`oauth2Login`, роли из `realm_access`). Профиль сессии: `SessionController` (`/api/me`, `/api/csrf` — без приёма пароля).
2. Регистратор создаёт заявку. Дверь проксирует `/api/repairs/**` через Spring Cloud Gateway с `TokenRelay=` (`gateway/.../application.yml`). API двери для сотрудника: `SessionController` (`/api/csrf`, `/api/me`).
3. Сервис заявок пишет строку, историю, слот оборудования и **строку outbox** в одной транзакции `create` в `RepairTransactions.java`.
4. Руководитель переводит в `APPROVED`: `transition` фиксирует статус, `notificationState=PENDING`, пишет outbox `status_changed`. **Синхронного** вызова notify в HTTP-запросе нет — доставку делает `NotificationDeliveryRelay` (фон, OAuth HTTP).
5. Мастер переводит `APPROVED` → `IN_PROGRESS` → `DONE`. Когда статус конечный (`REJECTED`, `DONE`, `CANCELLED`), пометка «оборудование занято» снимается. Следующую заявку на тот же аппарат можно подать.

При первом пустом запуске две учебные заявки кладёт `repair-service/src/main/java/ru/clinic/repairs/repair/app/DemoDataSeeder.java`: принтер регистратуры `REP-1000` и автоклав `REP-1001`. Если в базе уже есть строки, он ничего не добавляет.

**Сказать преподавателю:** «Заявка рождается у регистратора, решение принимает руководитель, работу ведёт мастер. Администратор умеет отменить, но не согласовать: это разные обязанности. Правила шагов в `RepairWorkflow`, запись в базу в `RepairTransactions`.»

## Данные

Таблица — лист в базе: одинаковые колонки, много строк. Программа заявки не создаёт таблицы сама. Таблицы описаны файлами миграций. Миграция — SQL-файл, который применяется один раз и больше не правится.

- `repair-service/src/main/resources/db/migration/V1__create_repair.sql` — таблицы заявок, истории, ключей повтора и «оборудование занято».
- `repair-service/src/main/resources/db/migration/V2__add_location.sql` — новая колонка «где стоит». Старые строки остаются годными: поле можно не заполнять.
- `repair-service/src/main/resources/db/migration/V3__align_postgres_schema.sql` — `version` с backfill и `NOT NULL DEFAULT 0`, ключ `id` как UUID (как в работе 1 курса).
- `repair-service/src/main/resources/db/migration/V4__outbox_events.sql` — transactional outbox (работа 10 курса, адаптация).

Настройка `ddl-auto: validate` в `repair-service/src/main/resources/application.yml` значит: сверка классов с уже созданными таблицами. Если класс и таблица разъехались, программа не стартует, а не чинит базу молча.

Класс строки заявки: `repair-service/src/main/java/ru/clinic/repairs/repair/persistence/RepairRequestEntity.java`. Наружу уходит другой объект, без внутреннего номера версии: `repair-service/src/main/java/ru/clinic/repairs/repair/api/RepairPayloads.java`, запись `RepairResponse`.

Три правила, которые защищают данные:

- На одно оборудование в одном филиале только одна незакрытая заявка. Повтор даёт ответ 409 и код `EQUIPMENT_BUSY`. Текст в `RepairTransactions.create`.
- Повторное создание с тем же заголовком `Idempotency-Key` и тем же текстом возвращает ту же заявку, заголовок `Idempotency-Replayed: true`. Тот же ключ и другой текст — ответ 422, код `IDEMPOTENCY_MISMATCH`. Ключ — это UUID, случайный стандартный идентификатор, который придумывает клиент.
- Поле `version` в сущности — оптимистичная блокировка: способ поймать двух людей, которые сохраняют одну строку одновременно. Второй получает 409 и текст «Заявку уже изменил другой сотрудник». Обработчик: `repair-service/src/main/java/ru/clinic/repairs/repair/api/ApiExceptionHandler.java`.

Рабочая база — PostgreSQL (`repair-service/src/main/resources/application.yml`, `127.0.0.1:5432/clinic`). Flyway применяет V1–V3 при старте. Дверь в базу не ходит.

**Сказать преподавателю:** «Владелец данных — сервис заявок. V3 выравнивает схему под курс: UUID и `version`. Старый H2-файл в `data/` — архив; перенос в Postgres — отдельный сценарий, не часть обычного `./run.sh`.»

## Кто что может

Роль — подпись к человеку: регистратор, руководитель, мастер, администратор. Подпись проверяется дважды, и это нарочно.

Первая проверка на двери: человек вошёл. Настройка: `gateway/.../SecurityConfig.java` (`SecurityWebFilterChain`, WebFlux). Чужому без входа — 401 JSON.

Вторая проверка у владельца данных. Над методами стоят аннотации `@PreAuthorize` в `repair-service/src/main/java/ru/clinic/repairs/repair/api/RepairController.java`:

- создать заявку может только `RECEPTIONIST`;
- список и одну заявку видят все четыре роли;
- сменить статус могут `LEAD`, `TECHNICIAN`, `ADMIN`.

Дальше `RepairWorkflow.check` смотрит конкретный шаг. Мастер может вызвать метод смены статуса, но согласовать ему нельзя: ответ 403 и текст «Роли TECHNICIAN нельзя перевести заявку в APPROVED». Регистратор до этого метода даже не доходит: 403 «Этой роли нельзя выполнять такое действие».

Как отличить, кто отказал. Сообщение двери: «Недостаточно прав или нет ключа CSRF». Сообщение сервиса заявок: «Этой роли нельзя выполнять такое действие» или «Роли … нельзя». Если в журнале двери есть строка `сервис заявок ответил 403`, вызов до владельца дошёл.

Прямой вызов `http://127.0.0.1:8081/api/repairs` без Bearer JWT отвечает 401 «Нужен Bearer JWT Keycloak». Проверка: `repair-service/.../SecurityConfig.java` — resource server, `issuer-uri` и audience `repair-service`. Чужой `aud` отклоняется до проверки роли.

Сессия двери — Spring Session Redis: cookie `SESSION` (HttpOnly), access token в Redis, не в localStorage. После входа — `sessionFixation().migrateSession()` в `SecurityConfig`.

CSRF на двери остаётся: `GET /api/csrf`, заголовок `X-XSRF-TOKEN` на изменяющие запросы.

Машинный вызов в notify: `repair-service` берёт токен client credentials (`clinic-notify`, роль `NOTIFY_CALLER`) через `NotifyClientCredentialsInterceptor`. Notify проверяет audience `notify-service` и `@PreAuthorize("hasRole('NOTIFY_CALLER')")` в `NotifyController`.

Секреты OAuth и пароли — только `${CLINIC_*}` из `.env` (realm рендерится `render-realm.sh`). Подробнее: `docs/gateway-oauth-validation.md`.

**Сказать преподавателю:** «Дверь — BFF: OAuth code, Redis, CSRF. К заявкам — user JWT. К письмам — отдельный service token, не пароль человека.»

## Журнал, метрики, трасса

Номер запроса (`X-Request-ID`) — одна строка UUID на весь путь, чтобы три журнала искались одной фразой. Один допустимый UUID (в том числе заглавные буквы) приводится к нижнему регистру; кривой, пустой или повторённый заголовок заменяется новым UUID. Код: `common/src/main/java/ru/clinic/repairs/common/RequestIds.java` и фильтр `common/src/main/java/ru/clinic/repairs/common/RequestCorrelationFilter.java`. Фильтр стоит раньше проверки входа, поэтому отказ тоже попадает в журнал.

Трасса (`traceparent`) — стандартный заголовок «к какому общему пути относится этот кусок». Тот же номер уходит в Tempo фоном: запрос не ждёт сборщик, мёртвый Tempo заявку не подвешивает. Разбор заголовка: `common/src/main/java/ru/clinic/repairs/common/TraceContext.java`. Отправка: `TraceExport`. На исходящем вызове новый кусок ставит `common/src/main/java/ru/clinic/repairs/common/CorrelationInterceptor.java`.

В журнале ищите скобки `request=… trace=… span=… parent=…`. `trace` одинаковый на двери, в заявках и в уведомлениях. `span` разный: это номер куска работы на этом процессе. `parent` у следующего процесса — номер того куска, которым предыдущий сделал вызов.

Ошибка в JSON содержит то же поле `requestId`, что и заголовок ответа. Сборка ответа: `common/src/main/java/ru/clinic/repairs/common/SecurityResponses.java`.

Метрика — счётчик, который можно спросить у программы. Счётчики заявок: `repair-service/src/main/java/ru/clinic/repairs/repair/app/RepairMetrics.java`. Смотреть их здесь, не на двери сотрудника:

`http://127.0.0.1:9081/actuator/prometheus`

После согласования там есть строки `clinic_repairs_transitions_total` и `clinic_notify_calls_total`. После создания заявки появляется `clinic_repairs_opened_total`. Номер заявки в метрики не кладётся: иначе на каждую заявку заводилась бы новая кривая, и хранилище раздулось бы.

Адрес `9081` слушает только `127.0.0.1`. На бизнес-порту двери `8088` Prometheus не отдаётся; scrape только с `127.0.0.1:9088`.

SLO чтения заявок (работа 7): дашборд `clinic-repair-read-slo`, правила в `infra/prometheus/alerts.yml`, Alertmanager на `:9093`. Проверка конфигов: `./scripts/validate-observability.sh`.

**Сказать преподавателю:** «Один `trace` в трёх журналах и в Tempo; SLI на GET `/api/repairs`, цель 99,5% быстрее 500 ms. Номера заявки в метриках нет.»

## Повтор, предохранители и доставка письма

Настройки в `repair-service/.../application.yml` (`clinic.*`, `clinic.resilience.*`). Цепочка исходящего HTTP к notify: **rate limiter → bulkhead → circuit breaker → retry** (`NotifyProtection`, затем `NotifyRetry` в `NotifyClient`). Таймауты: connect 400 ms, read 800 ms; retry-budget 2600 ms; до **2 попыток**; повтор при 429/502/503/504 и сетевых сбоях.

Учебная задержка: `notify-service` `first-delay: 1500ms` — первая попытка не укладывается в read-timeout, вторая проходит; `Idempotency-Key` = id заявки.

Согласование **не ждёт** письмо в том же HTTP-запросе: `RepairApplicationService.transition` только коммитит данные; `NotificationDeliveryRelay` шлёт POST с OAuth и переводит `notificationState` `PENDING` → `SENT`.

Дверь к заявкам не повторяет; `response-timeout: 4s` на маршруте SCG; обрыв → **502** (`ClinicUpstreamErrorWebExceptionHandler`).

В курсе (работа 9) опциональное «чтение рекомендаций» деградирует в ответе `degraded=true`. Здесь согласование **критично** — пустой «успех» в API списка заявок не подменяет отказ письма; см. [pka-adaptation.md](pka-adaptation.md).

**Сказать преподавателю:** «Предохранители и retry на исходящем notify. Статус APPROVED уже в базе; письмо догоняет relay. Outbox на те же события — в RabbitMQ и audit notify.»

## Почему статус — это правило согласованности

Согласованность здесь значит: в базе не бывает состояния, которого процесс клиники не предусматривает, и письмо не отменяет уже принятое решение.

Транзакция `RepairTransactions` держит статус, историю, слот оборудования и **запись outbox**. Сеть (HTTP notify, RabbitMQ) — снаружи этой границы.

Если письмо не ушло, `APPROVED` остаётся, `notificationState` остаётся `PENDING` до успешного relay. События домена могут дойти в audit notify позже через outbox relay — отдельный канал согласованности.

Два разных потерянных ответа чинятся по-разному:

- Потеряли ответ на создание. Клиент повторяет тот же `Idempotency-Key` и получает ту же заявку, вторую строку база не создаёт.
- Потеряли ответ на согласование. Повторное «согласовать» получает 409 `ILLEGAL_TRANSITION`, потому что статус уже `APPROVED`. Нужно открыть заявку и прочитать её.

Конечные статусы снимают бронь оборудования. Иначе отклонённая заявка навсегда блокировала бы аппарат.

**Сказать преподавателю:** «Я выбираю местную транзакцию вокруг статуса и не держу её открытой на время сетевого вызова. Распределённую транзакцию на два сервиса я не строю: уведомление идемпотентно по id заявки и может опоздать.»

## Как это выпускали бы

Образ — упакованная программа с нужной версией Java. Один рецепт на три образа: `Dockerfile`. Аргумент `SERVICE` выбирает, какой jar класть внутрь. Имена, которые написаны в начале файла:

- `clinic-repair:1.0.0`
- `clinic-notify:1.0.0`
- `clinic-gateway:1.0.0`

Порядок выкладки: сначала заявки (они применяют миграции), потом уведомления, потом дверь. На каждый новый экземпляр смотрят `GET /readyz`. Пока он не ответил 200, сотрудников на него не пускают. Если новый экземпляр не готов, его останавливают и оставляют предыдущий тег, например `0.9.0`.

Миграция V2 совместима: старая программа могла бы читать строки и без «где стоит». Поэтому на время выкладки старый и новый экземпляр заявок не спорят из-за этой колонки. Файл, который уже применился, не редактируют. Миграцию, которая переписывает старые данные, откатить сменой тега нельзя: образ можно вернуть, а строки уже другие.

Сессии двери в Redis — несколько экземпляров gateway могли бы делить вход (нужен общий Redis). Postgres и Keycloak для локального стенда поднимает Docker (`./infra-up.sh`).

Образы приложений описаны в `Dockerfile`; инфраструктура — в `docker-compose.lab9.yml`.

**Сказать преподавателю:** «Выпуск — это три тега и порядок: владелец данных, затем сосед, затем дверь. Проверка — `/readyz`. Откат — предыдущий тег, если готовность не наступила и миграция была совместимой.»

## Что сказать за три минуты

Можно почти дословно:

«Три программы Spring Boot. Дверь WebFlux на 8088: Keycloak :8085, Redis, `TokenRelay` к заявкам. Postgres у repair-service, outbox V4, события в RabbitMQ, audit в notify. Согласование коммитится с `PENDING`; письмо догоняет `NotificationDeliveryRelay` с retry и предохранителями.

Один номер `trace` пишется в три журнала. Метрики лежат на `127.0.0.1:9081`, без id заявки. Выпуск описан в `Dockerfile`: сначала сервис с миграциями, готовность через `/readyz`, при неудаче оставляем прежний тег.»

Если попросят показать файл, открывайте в таком порядке:

1. `repair-service/src/main/java/ru/clinic/repairs/repair/domain/RepairWorkflow.java`
2. `repair-service/src/main/java/ru/clinic/repairs/repair/app/RepairApplicationService.java`
3. `gateway/src/main/resources/application.yml` (маршрут `TokenRelay=`)
4. `common/src/main/java/ru/clinic/repairs/common/RequestCorrelationFilter.java`
5. `Dockerfile`

## Короткие ответы

**Почему не один процесс?** Иначе нечего показать про сеть: нет чужого таймаута, нет чужого журнала, дверь неотличима от базы.

<details><summary>Исторический срез (сервлетная дверь)</summary>

Раньше проксирование делал `RepairGatewayController` и `BearerTokenRelayInterceptor` на порту 8080. Сейчас — Spring Cloud Gateway WebFlux и фильтр `TokenRelay=` на **8088** (как в практической № 5 курса).

</details>

**Почему Postgres в Docker?** Как в курсе: Flyway, UUID, `version`. Локально Postgres в compose; старый H2 остаётся в `data/` до явного переноса.

**Где пароли?** В `.env` после `init-local-env.sh`; realm рендерится перед Keycloak. В git не кладут `.env`.

**Что будет, если два руководителя нажмут «согласовать»?** Одна запись пройдёт. Вторая получит 409: либо статус уже сменился, либо версия строки не совпала.

**Что будет, если уведомление так и не ответит?** Заявка останется согласованной, `notificationState` будет `PENDING`. Журнал сервиса заявок: «заявка уже согласована, уведомление не отправилось».

**Где автоматическая проверка?** `./mvnw test`, `./scripts/validate-observability.sh`; примеры: `GatewayRoutesTest`, `NotifyProtectionTest`, `OutboxIntegrationTest`, `ClinicOutboxInboxEndToEndIntegrationTest`, `ClinicKeycloakRealmTest`. Ручной OAuth — `docs/gateway-oauth-validation.md`. Карта работ 5/7–10 — [pka-adaptation.md](pka-adaptation.md).

## Отличия от книжного стенда LMS

| Тема курса | Адаптация в клинике |
| --- | --- |
| BFF `8088`, `TokenRelay=` | Реализовано (`gateway` WebFlux) |
| SLO 99,5% / 500 ms, алерт, p95 | `infra/prometheus/alerts.yml`, дашборд `clinic-repair-read-slo` |
| Retry + идемпотентность | Notify retry + `Idempotency-Key` на создание заявки |
| CB / bulkhead / limiter | `NotifyProtection` на HTTP notify (не `degraded` на GET заявок) |
| Transactional outbox → RabbitMQ → inbox/DLQ | V4 + `OutboxRelay` + `notify` audit |
| Книжные `verify-*.ps1`, Toxiproxy, AsyncAPI books | Нет; свои JUnit и bash-проверки |

Локальный запуск: `init-local-env.sh` → `infra-up.sh` → (опционально) `obs-up.sh` → `run.sh`.
