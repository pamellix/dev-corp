package ru.clinic.repairs.repair.outbox;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Autowired;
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
class OutboxRelayIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName("clinic_outbox_it");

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

    @BeforeEach
    void resetOutbox() {
        jdbc.update("DELETE FROM outbox_events");
        jdbc.update("DELETE FROM repair_history");
        jdbc.update("DELETE FROM repair_idempotency");
        jdbc.update("DELETE FROM open_equipment");
        jdbc.update("DELETE FROM repair_request");
        rabbitAdmin.initialize();
    }

    @Test
    void relayMarksPublishedAfterConfirm() {
        CreateRepairRequest request = new CreateRepairRequest("A", "B", "C", null);
        transactions.create(request, "actor", "RECEPTIONIST", UUID.randomUUID().toString());
        UUID eventId = jdbc.queryForObject("SELECT id FROM outbox_events LIMIT 1", UUID.class);
        assertNull(jdbc.queryForObject("SELECT published_at FROM outbox_events WHERE id = ?", Object.class, eventId));

        relay.publishPending();
        assertNotNull(jdbc.queryForObject("SELECT published_at FROM outbox_events WHERE id = ?", Object.class, eventId));
    }
}