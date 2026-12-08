package ru.clinic.repairs.notify;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import ru.clinic.repairs.notify.messaging.RepairAuditService;
import ru.clinic.repairs.notify.messaging.RepairEventEnvelope;
import ru.clinic.repairs.notify.messaging.RepairMessagingContract;
import ru.clinic.repairs.notify.support.NotifyTestJwtDecoder;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(
        properties = {
            "clinic.notify.messaging.enabled=false",
            "spring.security.oauth2.resourceserver.jwt.issuer-uri=http://127.0.0.1:8085/realms/clinic"
        })
@Import(NotifyTestJwtDecoder.class)
class AuditDeliveryIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName("clinic_notify_it");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @Autowired
    RepairAuditService audit;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ObjectMapper json;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM notify.audit_entries");
        jdbc.update("DELETE FROM notify.processed_messages");
    }

    @Test
    void duplicateDeliveryWritesOneAuditRow() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID repairId = UUID.randomUUID();
        var message = MessageBuilder.withBody(envelopeBytes(eventId, repairId))
                .setContentType("application/json")
                .build();
        audit.record(message);
        audit.record(message);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM notify.processed_messages", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM notify.audit_entries", Integer.class));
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