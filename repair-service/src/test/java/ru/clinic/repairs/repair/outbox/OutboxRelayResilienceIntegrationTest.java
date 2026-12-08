package ru.clinic.repairs.repair.outbox;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import ru.clinic.repairs.repair.api.RepairPayloads.CreateRepairRequest;
import ru.clinic.repairs.repair.app.RepairTransactions;
import ru.clinic.repairs.repair.support.RepairTestJwtDecoder;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(
        properties = {
            "clinic.outbox.relay.enabled=true",
            "clinic.notification-delivery.enabled=false",
            "clinic.seed=false",
            "spring.security.oauth2.resourceserver.jwt.issuer-uri=http://127.0.0.1:8085/realms/clinic"
        })
@Import(RepairTestJwtDecoder.class)
class OutboxRelayResilienceIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName("clinic_outbox_resilience");

    @Container
    static final GenericContainer<?> RABBIT =
            new GenericContainer<>(DockerImageName.parse("rabbitmq:3.13-management-alpine"))
                    .withExposedPorts(5672)
                    .withEnv("RABBITMQ_DEFAULT_USER", "clinic")
                    .withEnv("RABBITMQ_DEFAULT_PASS", "test-rabbit");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", () -> RABBIT.getMappedPort(5672));
        registry.add("spring.rabbitmq.username", () -> "clinic");
        registry.add("spring.rabbitmq.password", () -> "test-rabbit");
        registry.add("clinic.notify-url", () -> "http://127.0.0.1:9");
    }

    @Autowired
    RepairTransactions transactions;

    @Autowired
    OutboxRelay relay;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    RabbitAdmin rabbitAdmin;

    @Autowired
    @Qualifier("repairOutboxRabbitTemplate")
    RabbitTemplate rabbitTemplate;

    @Autowired
    ConnectionFactory connectionFactory;

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM outbox_events");
        jdbc.update("DELETE FROM repair_history");
        jdbc.update("DELETE FROM repair_idempotency");
        jdbc.update("DELETE FROM open_equipment");
        jdbc.update("DELETE FROM repair_request");
        if (RABBIT.isRunning()) {
            refreshBroker();
        }
    }

    private boolean refreshBroker() {
        if (connectionFactory instanceof CachingConnectionFactory caching) {
            caching.resetConnection();
        }
        rabbitAdmin.initialize();
        return true;
    }

    @Test
    void unroutableMandatoryReturnDoesNotMarkPublished() {
        UUID id = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO outbox_events (id, event_type, routing_key, payload, occurred_at, attempt_count, next_attempt_at)
                VALUES (?, 'repair.created.v1', 'totally.unroutable', '{"eventId":"%s"}', CURRENT_TIMESTAMP, 0, CURRENT_TIMESTAMP)
                """
                        .formatted(id),
                id);
        jdbc.update("UPDATE outbox_events SET next_attempt_at = CURRENT_TIMESTAMP WHERE id = ?", id);

        relay.publishPending();

        assertNull(jdbc.queryForObject("SELECT published_at FROM outbox_events WHERE id = ?", Object.class, id));
        assertEquals(
                1,
                jdbc.queryForObject(
                        "SELECT attempt_count FROM outbox_events WHERE id = ?",
                        Integer.class,
                        id));
    }

    @Test
    void concurrentRelaysPublishAtMostOnce() throws Exception {
        transactions.create(
                new CreateRepairRequest("X", "Y", "Z", null),
                "actor",
                "RECEPTIONIST",
                UUID.randomUUID().toString());
        UUID eventId = jdbc.queryForObject("SELECT id FROM outbox_events LIMIT 1", UUID.class);
        jdbc.update("UPDATE outbox_events SET next_attempt_at = CURRENT_TIMESTAMP WHERE id = ?", eventId);

        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < 2; i++) {
                pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    relay.publishPending();
                    return null;
                });
            }
            start.countDown();
            pool.shutdown();
            assert pool.awaitTermination(20, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertNotNull(jdbc.queryForObject("SELECT published_at FROM outbox_events WHERE id = ?", Object.class, eventId));
        Message first = rabbitTemplate.receive(OutboxRabbitConfiguration.AUDIT_QUEUE, 3000);
        assertNotNull(first);
        assertNull(rabbitTemplate.receive(OutboxRabbitConfiguration.AUDIT_QUEUE, 500));
    }
}