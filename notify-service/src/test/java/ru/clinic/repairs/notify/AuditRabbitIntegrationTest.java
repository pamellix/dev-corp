package ru.clinic.repairs.notify;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import ru.clinic.repairs.notify.messaging.RepairEventEnvelope;
import ru.clinic.repairs.notify.messaging.RepairMessagingContract;
import ru.clinic.repairs.notify.support.NotifyTestJwtDecoder;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(
        properties = {
            "clinic.notify.messaging.enabled=true",
            "spring.security.oauth2.resourceserver.jwt.issuer-uri=http://127.0.0.1:8085/realms/clinic"
        })
@Import(NotifyTestJwtDecoder.class)
class AuditRabbitIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName("clinic_notify_rabbit_it");

    @Container
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3.13-management-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", RABBIT::getAmqpPort);
        registry.add("spring.rabbitmq.username", RABBIT::getAdminUsername);
        registry.add("spring.rabbitmq.password", RABBIT::getAdminPassword);
    }

    @Autowired
    RabbitTemplate rabbitTemplate;

    @Autowired
    RabbitAdmin rabbitAdmin;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ObjectMapper json;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM notify.audit_entries");
        jdbc.update("DELETE FROM notify.processed_messages");
        rabbitAdmin.purgeQueue(RepairMessagingContract.AUDIT_QUEUE, false);
        rabbitAdmin.purgeQueue(RepairMessagingContract.AUDIT_DLQ, false);
        rabbitAdmin.initialize();
    }

    @Test
    void duplicateRabbitDeliveriesCreateOneAuditEffect() throws Exception {
        byte[] body = envelopeBytes(UUID.randomUUID(), UUID.randomUUID());
        publish(body);
        publish(body);
        await()
                .atMost(Duration.ofSeconds(20))
                .until(() -> jdbc.queryForObject("SELECT COUNT(*) FROM notify.audit_entries", Integer.class) == 1);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM notify.processed_messages", Integer.class));
    }

    @Test
    void poisonMessageGoesToDlqWithoutInbox() {
        Message poison = MessageBuilder.withBody("{\"invalid\":true}".getBytes(StandardCharsets.UTF_8))
                .setContentType("application/json")
                .build();
        rabbitTemplate.send(RepairMessagingContract.EXCHANGE, RepairMessagingContract.CREATED, poison);

        await().atMost(Duration.ofSeconds(40)).until(() -> dlqDepth() >= 1);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM notify.processed_messages", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM notify.audit_entries", Integer.class));
    }

    private int dlqDepth() {
        var props = rabbitAdmin.getQueueProperties(RepairMessagingContract.AUDIT_DLQ);
        if (props == null || props.get("QUEUE_MESSAGE_COUNT") == null) {
            return 0;
        }
        return Integer.parseInt(props.get("QUEUE_MESSAGE_COUNT").toString());
    }

    private void publish(byte[] body) {
        rabbitTemplate.send(
                RepairMessagingContract.EXCHANGE,
                RepairMessagingContract.CREATED,
                MessageBuilder.withBody(body).setContentType("application/json").build());
    }

    private byte[] envelopeBytes(UUID eventId, UUID repairId) throws Exception {
        ObjectNode data = json.createObjectNode()
                .put("repairId", repairId.toString())
                .put("equipment", "Pump");
        RepairEventEnvelope envelope = new RepairEventEnvelope(
                eventId, RepairMessagingContract.CREATED, 1, Instant.now(), repairId.toString(), data);
        return json.writeValueAsBytes(envelope);
    }
}