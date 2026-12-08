package ru.clinic.repairs.repair.outbox;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import ru.clinic.repairs.repair.domain.RepairStatus;
import ru.clinic.repairs.repair.persistence.RepairRequestEntity;

import java.time.Instant;
import java.util.UUID;

@Service
public class RepairOutboxEvents {

    private final OutboxEventRepository outbox;
    private final ObjectMapper json;

    public RepairOutboxEvents(OutboxEventRepository outbox, ObjectMapper json) {
        this.outbox = outbox;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void repairCreated(RepairRequestEntity entity, UUID eventId, Instant occurredAt) {
        ObjectNode data = json.createObjectNode()
                .put("repairId", entity.getId().toString())
                .put("requestNumber", entity.getRequestNumber())
                .put("clinic", entity.getClinic())
                .put("equipment", entity.getEquipment())
                .put("status", entity.getStatus().name());
        append(eventId, RepairMessagingContract.CREATED, entity.getId(), occurredAt, data);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void statusChanged(
            RepairRequestEntity entity,
            RepairStatus from,
            String actor,
            UUID eventId,
            Instant occurredAt) {
        ObjectNode data = json.createObjectNode()
                .put("repairId", entity.getId().toString())
                .put("requestNumber", entity.getRequestNumber())
                .put("clinic", entity.getClinic())
                .put("equipment", entity.getEquipment())
                .put("fromStatus", from.name())
                .put("toStatus", entity.getStatus().name())
                .put("actor", actor);
        append(eventId, RepairMessagingContract.STATUS_CHANGED, entity.getId(), occurredAt, data);
    }

    private void append(
            UUID eventId, String eventType, UUID subject, Instant occurredAt, ObjectNode data) {
        RepairEventEnvelope envelope =
                new RepairEventEnvelope(eventId, eventType, 1, occurredAt, subject.toString(), data);
        try {
            String payload = json.writeValueAsString(envelope);
            OutboxEventEntity row = new OutboxEventEntity();
            row.setId(eventId);
            row.setEventType(eventType);
            row.setRoutingKey(eventType);
            row.setPayload(payload);
            row.setOccurredAt(occurredAt);
            row.setAttemptCount(0);
            row.setNextAttemptAt(occurredAt);
            outbox.save(row);
        } catch (Exception ex) {
            throw new IllegalStateException("Не удалось записать outbox", ex);
        }
    }
}