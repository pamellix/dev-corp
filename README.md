# Заявки на ремонт в клинике

Учебный проект для курса «Проектирование корпоративных приложений». Код уже написан.

**Пособие:** [docs/guide.md](docs/guide.md)

**Перенос работ ПКА 5, 7, 8, 9, 10 (факты из кода):** [docs/pka-adaptation.md](docs/pka-adaptation.md)

**Краткий запуск:** [docs/instruction.html](docs/instruction.html)

**OAuth/BFF:** [docs/gateway-oauth-validation.md](docs/gateway-oauth-validation.md)

**Keycloak, Grafana, RabbitMQ:** [docs/lab9-keycloak-grafana.md](docs/lab9-keycloak-grafana.md)

**Секреты, тома, H2-импорт, старый стенд:** [docs/local-secrets-and-volumes.md](docs/local-secrets-and-volumes.md)

## Запуск на своём компьютере

Нужны: Java 21, Docker, `redis-cli`, `curl`.

Секреты **только из окружения** — в yaml нет учебных дефолтов паролей. Первый раз:

```bash
./scripts/init-local-env.sh   # создаёт .env; повторный запуск откажется перезаписывать
```

Дальше (из корня, с подхватом `.env` через `infra/dev-env.sh`):

```bash
./infra-up.sh       # Redis :6379, Postgres :5432, Keycloak :8085
./infra/obs-up.sh   # RabbitMQ, Prometheus, Alertmanager, Loki, Tempo, Grafana (опционально, для работ 7–10)
./run.sh            # gateway :8088, repair :8081, notify :8082
```

- UI: http://127.0.0.1:8088 — Keycloak на :8085; пароль `receptionist` смотрите локально: `grep '^CLINIC_DEMO_USER_PASSWORD=' .env` (не публиковать).
- Остановка Java: `./stop.sh`
- Уже есть старые тома или другой `.env` — [local-secrets-and-volumes.md](docs/local-secrets-and-volumes.md) и [infra/keycloak/REIMPORT.md](infra/keycloak/REIMPORT.md).

### Перенос старых заявок из H2 (вручную)

Исходный H2 (`data/repair`, файл `data/repair.mv.db`) **только читается**, не удаляется. `./run.sh` импорт не запускает.

1. **Репетиция:** `./repair-service/scripts/import-h2-to-postgres.sh rehearse`
2. **В рабочую БД `clinic`** — только если `repair_request` ещё пуст (до первого старта `repair-service` / `DemoDataSeeder`):

```bash
./stop.sh
source infra/dev-env.sh    # CLINIC_DB_PASSWORD = пароль живого тома Postgres
./infra-up.sh
./repair-service/scripts/import-h2-to-postgres.sh import --confirm-target=clinic
./run.sh
```

Подробнее: [docs/guide.md](docs/guide.md), [docs/pka-adaptation.md](docs/pka-adaptation.md).

### Проверка

```bash
./mvnw test
./scripts/validate-observability.sh
```

Часть тестов требует Docker (Testcontainers, Keycloak, Postgres, RabbitMQ).