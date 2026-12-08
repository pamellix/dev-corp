package ru.clinic.repairs.notify.messaging;

import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@Service
public class RepairAuditService {

    private static final Logger log = LoggerFactory.getLogger(RepairAuditService.class);
    private static final Set<String> ALLOWED_TYPES =
            Set.of(RepairMessagingContract.CREATED, RepairMessagingContract.STATUS_CHANGED);

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public RepairAuditService(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional
    public void record(Message message) throws Exception {
        RepairEventEnvelope envelope = json.readValue(message.getBody(), RepairEventEnvelope.class);
        validate(envelope);
        UUID repairId = UUID.fromString(envelope.data().get("repairId").asText());
        Instant receivedAt = Instant.now();
        int inserted = jdbc.update(
                """
                INSERT INTO notify.processed_messages (event_id, processed_at)
                VALUES (?, ?)
                ON CONFLICT (event_id) DO NOTHING
                """,
                envelope.eventId(),
                Timestamp.from(receivedAt));
        if (inserted == 0) {
            log.info("repair_audit_duplicate eventId={}", envelope.eventId());
            return;
        }
        jdbc.update(
                """
                INSERT INTO notify.audit_entries (event_id, event_type, repair_id, payload, received_at)
                VALUES (?, ?, ?, ?, ?)
                """,
                envelope.eventId(),
                envelope.eventType(),
                repairId,
                new String(message.getBody()),
                Timestamp.from(receivedAt));
        log.info("repair_audit_processed eventId={} type={}", envelope.eventId(), envelope.eventType());
    }

    private static void validate(RepairEventEnvelope envelope) {
        if (envelope.eventId() == null
                || envelope.eventType() == null
                || envelope.eventVersion() != 1
                || envelope.occurredAt() == null
                || envelope.data() == null
                || !envelope.data().hasNonNull("repairId")
                || !ALLOWED_TYPES.contains(envelope.eventType())) {
            throw new IllegalArgumentException("Invalid repair domain event");
        }
    }
}