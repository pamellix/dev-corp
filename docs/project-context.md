# Контекст проекта

Внутренние заявки на ремонт для небольшой сети клиник. Регистратор подаёт заявку, руководитель согласует или отклоняет, мастер переводит её в работу и закрывает, администратор может отменить.

Стек: Java 21, Spring Boot, Maven. Три процесса: **WebFlux gateway** (8088, Spring Cloud Gateway + BFF), `repair-service` (8081), `notify-service` (8082). Заявки и outbox — **PostgreSQL** (Flyway V1–V4). Вход: Keycloak (**8085**), Authorization Code, сессия **Redis**, `TokenRelay` к repair. Notify — JWT client credentials; доменные события — **RabbitMQ** + audit/inbox в схеме `notify`.

Секреты: `.env` через `./scripts/init-local-env.sh` (не перезаписывает существующий файл). См. [pka-adaptation.md](pka-adaptation.md).

```bash
./infra-up.sh
./infra/obs-up.sh   # при необходимости observability + RabbitMQ
./run.sh
```

Пособие: [guide.md](guide.md). Соответствие работам ПКА 5/7–10: [pka-adaptation.md](pka-adaptation.md) (дайджест курса, не полный книжный архив).