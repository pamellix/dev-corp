# Контекст проекта

Внутренние заявки на ремонт для небольшой сети клиник. Регистратор подаёт заявку, руководитель согласует или отклоняет, мастер переводит её в работу и закрывает, администратор может отменить. Согласование и отмена — разные обязанности.

Стек: Java 21, Spring Boot, Maven. Три процесса: дверь `gateway` (8080), владелец данных `repair-service` (8081), уведомления `notify-service` (8082). Заявки — **PostgreSQL** (Flyway V1–V3). Вход: Keycloak (8083), Authorization Code, сессия в **Redis**, cookie `SESSION`. Между сервисами — Bearer JWT (`repair-service` / `notify-service`), notify вызывается по **client credentials** (`clinic-notify`, роль `NOTIFY_CALLER`).

Инфраструктура локально: `./infra-up.sh` (Redis, Postgres, Keycloak) или полный `docker-compose.lab9.yml` (+ Prometheus, Loki, Tempo, Grafana).

Пособие: [guide.md](guide.md). Запуск: [instruction.html](instruction.html).

```bash
./infra-up.sh   # Postgres default password clinic
./run.sh
```

Остановка приложений: `./stop.sh`.

Классы запуска: `gateway/.../GatewayApplication.java`, `repair-service/.../RepairApplication.java`, `notify-service/.../NotifyApplication.java`.

Учебные пользователи Keycloak realm `clinic`: `receptionist` / `desk123`, `lead` / `lead123`, `technician` / `tech123`, `admin` / `admin123` (пароль только на форме Keycloak).

H2 в `data/` сохраняется; runtime — Postgres. Импорт вручную: `…/import-h2-to-postgres.sh rehearse` или `import --confirm-target=clinic` в пустую `clinic` до первого `repair-service` (не при `./run.sh`).