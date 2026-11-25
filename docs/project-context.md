# Контекст проекта

Внутренние заявки на ремонт для небольшой сети клиник. Регистратор подаёт заявку, руководитель согласует или отклоняет, мастер переводит её в работу и закрывает, администратор может отменить. Согласование и отмена — разные обязанности.

Стек: Java 21, Spring Boot 4.1.2, Maven. Три процесса: дверь `gateway` (8080), владелец данных `repair-service` (8081), уведомления `notify-service` (8082). База — файл H2 в режиме PostgreSQL, миграции Flyway. Повтор вызова уведомления — Resilience4j. Сотрудник запускает всё одной командой и код не пишет.

Пособие: `/cursor/stores/bc-455b6604-f743-44d6-90d8-86e44f72f410/docs/guide.md`

Запуск из `/agent/clinic-repairs`:

```bash
./run.sh
```

Остановка: `./stop.sh`.

Классы, с которых стартуют процессы:

- `/agent/clinic-repairs/gateway/src/main/java/ru/clinic/repairs/gateway/GatewayApplication.java`
- `/agent/clinic-repairs/repair-service/src/main/java/ru/clinic/repairs/repair/RepairApplication.java`
- `/agent/clinic-repairs/notify-service/src/main/java/ru/clinic/repairs/notify/NotifyApplication.java`

Учебные входы: `receptionist` / `desk123`, `lead` / `lead123`, `technician` / `tech123`, `admin` / `admin123`.
