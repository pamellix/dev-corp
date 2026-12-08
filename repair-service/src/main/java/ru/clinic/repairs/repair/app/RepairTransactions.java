package ru.clinic.repairs.repair.app;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.clinic.repairs.repair.api.ApiException;
import ru.clinic.repairs.repair.api.RepairPayloads.CreateRepairRequest;
import ru.clinic.repairs.repair.api.RepairPayloads.Created;
import ru.clinic.repairs.repair.api.RepairPayloads.HistoryLine;
import ru.clinic.repairs.repair.api.RepairPayloads.RepairResponse;
import ru.clinic.repairs.repair.domain.RepairStatus;
import ru.clinic.repairs.repair.domain.RepairWorkflow;
import ru.clinic.repairs.repair.domain.TransitionDenied;
import ru.clinic.repairs.repair.persistence.IdempotencyEntity;
import ru.clinic.repairs.repair.persistence.IdempotencyRepository;
import ru.clinic.repairs.repair.persistence.OpenEquipmentEntity;
import ru.clinic.repairs.repair.persistence.OpenEquipmentRepository;
import ru.clinic.repairs.repair.persistence.RepairHistoryEntity;
import ru.clinic.repairs.repair.persistence.RepairHistoryRepository;
import ru.clinic.repairs.repair.persistence.RepairRequestEntity;
import ru.clinic.repairs.repair.outbox.RepairOutboxEvents;
import ru.clinic.repairs.repair.persistence.RepairRequestRepository;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class RepairTransactions {

    private static final Pattern KEY = Pattern.compile(
            "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");

    private final RepairRequestRepository requests;
    private final RepairHistoryRepository history;
    private final IdempotencyRepository idempotency;
    private final OpenEquipmentRepository openEquipment;
    private final EntityManager entityManager;
    private final RepairOutboxEvents outbox;

    public RepairTransactions(
            RepairRequestRepository requests,
            RepairHistoryRepository history,
            IdempotencyRepository idempotency,
            OpenEquipmentRepository openEquipment,
            EntityManager entityManager,
            RepairOutboxEvents outbox) {
        this.requests = requests;
        this.history = history;
        this.idempotency = idempotency;
        this.openEquipment = openEquipment;
        this.entityManager = entityManager;
        this.outbox = outbox;
    }

    @Transactional
    public Created create(CreateRepairRequest request, String actor, String role, String idempotencyKey) {
        String key = normalizeKey(idempotencyKey);
        String clinic = require(request.clinic(), "Укажите филиал");
        String equipment = require(request.equipment(), "Укажите оборудование");
        String description = require(request.description(), "Опишите поломку");
        String location = Fingerprint.clean(request.location());
        if (location.isEmpty()) {
            location = null;
        }
        String fingerprint = Fingerprint.of(clinic, equipment, description, location);
        var existing = idempotency.findByActorAndIdempotencyKey(actor, key);
        if (existing.isPresent()) {
            if (!existing.get().getFingerprint().equals(fingerprint)) {
                throw new ApiException(422, "IDEMPOTENCY_MISMATCH", "Тот же ключ, но другие данные заявки");
            }
            return new Created(toResponse(load(existing.get().getRequestId()), role), true);
        }
        if (openEquipment.existsByClinicAndEquipment(clinic, equipment)) {
            throw new ApiException(409, "EQUIPMENT_BUSY", "На это оборудование уже есть незакрытая заявка");
        }
        Instant now = Instant.now();
        RepairRequestEntity entity = new RepairRequestEntity();
        entity.setId(UUID.randomUUID());
        entity.setRequestNumber(nextNumber());
        entity.setClinic(clinic);
        entity.setEquipment(equipment);
        entity.setDescription(description);
        entity.setLocation(location);
        entity.setStatus(RepairStatus.SUBMITTED);
        entity.setCreatedBy(actor);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        requests.save(entity);
        history.save(historyLine(entity.getId(), null, RepairStatus.SUBMITTED, actor, null, now));
        OpenEquipmentEntity slot = new OpenEquipmentEntity();
        slot.setClinic(clinic);
        slot.setEquipment(equipment);
        slot.setRequestId(entity.getId());
        openEquipment.save(slot);
        IdempotencyEntity mark = new IdempotencyEntity();
        mark.setActor(actor);
        mark.setIdempotencyKey(key);
        mark.setFingerprint(fingerprint);
        mark.setRequestId(entity.getId());
        idempotency.save(mark);
        outbox.repairCreated(entity, UUID.randomUUID(), now);
        return new Created(toResponse(entity, role), false);
    }

    @Transactional
    public RepairResponse transition(UUID id, RepairStatus to, String comment, String actor, String role) {
        RepairRequestEntity entity = load(id);
        try {
            RepairWorkflow.check(entity.getStatus(), to, role, comment);
        } catch (TransitionDenied ex) {
            throw map(ex);
        }
        RepairStatus from = entity.getStatus();
        Instant now = Instant.now();
        entity.setStatus(to);
        if (comment != null && !comment.isBlank()) {
            entity.setDecisionComment(comment.trim());
        }
        entity.setUpdatedAt(now);
        if (to == RepairStatus.APPROVED) {
            entity.setNotificationState("PENDING");
        }
        requests.save(entity);
        history.save(historyLine(id, from, to, actor, comment == null ? null : comment.trim(), now));
        if (RepairWorkflow.terminal(to)) {
            openEquipment.deleteByRequestId(id);
        }
        outbox.statusChanged(entity, from, actor, UUID.randomUUID(), now);
        return toResponse(entity, role);
    }

    @Transactional
    public RepairResponse markNotification(UUID id, String state, String role) {
        RepairRequestEntity entity = load(id);
        entity.setNotificationState(state);
        entity.setUpdatedAt(Instant.now());
        requests.save(entity);
        return toResponse(entity, role);
    }

    @Transactional(readOnly = true)
    public List<RepairResponse> list(String role) {
        return requests.findAllByOrderByCreatedAtDesc().stream()
                .map(entity -> toResponse(entity, role))
                .toList();
    }

    @Transactional(readOnly = true)
    public RepairResponse get(UUID id, String role) {
        return toResponse(load(id), role);
    }

    private RepairRequestEntity load(UUID id) {
        return requests.findById(id).orElseThrow(() -> new ApiException(404, "NOT_FOUND", "Заявка не найдена"));
    }

    private String nextNumber() {
        Object value = entityManager.createNativeQuery("SELECT nextval('repair_number_seq')").getSingleResult();
        return "REP-" + ((Number) value).longValue();
    }

    private static RepairHistoryEntity historyLine(
            UUID requestId, RepairStatus from, RepairStatus to, String actor, String comment, Instant at) {
        RepairHistoryEntity line = new RepairHistoryEntity();
        line.setRequestId(requestId);
        line.setFromStatus(from);
        line.setToStatus(to);
        line.setActor(actor);
        line.setComment(comment);
        line.setCreatedAt(at);
        return line;
    }

    private RepairResponse toResponse(RepairRequestEntity entity, String role) {
        List<HistoryLine> lines = history.findByRequestIdOrderByCreatedAtAsc(entity.getId()).stream()
                .map(line -> new HistoryLine(
                        line.getFromStatus(), line.getToStatus(), line.getActor(), line.getComment(), line.getCreatedAt()))
                .toList();
        List<RepairStatus> actions = RepairWorkflow.allowed(entity.getStatus(), role);
        return new RepairResponse(
                entity.getId(),
                entity.getRequestNumber(),
                entity.getClinic(),
                entity.getEquipment(),
                entity.getDescription(),
                entity.getLocation(),
                entity.getStatus(),
                entity.getStatus().title(),
                entity.getCreatedBy(),
                entity.getDecisionComment(),
                entity.getNotificationState(),
                actions,
                lines,
                entity.getUpdatedAt());
    }

    private static ApiException map(TransitionDenied ex) {
        return switch (ex.code()) {
            case "ROLE" -> new ApiException(403, "FORBIDDEN", ex.getMessage());
            case "COMMENT" -> new ApiException(400, "VALIDATION", ex.getMessage());
            default -> new ApiException(409, "ILLEGAL_TRANSITION", ex.getMessage());
        };
    }

    private static String normalizeKey(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiException(400, "VALIDATION", "Нужен заголовок Idempotency-Key");
        }
        String key = raw.trim().toLowerCase(Locale.ROOT);
        if (!KEY.matcher(key).matches()) {
            throw new ApiException(400, "VALIDATION", "Idempotency-Key должен быть UUID");
        }
        return key;
    }

    private static String require(String value, String message) {
        String cleaned = Fingerprint.clean(value);
        if (cleaned.isEmpty()) {
            throw new ApiException(400, "VALIDATION", message);
        }
        return cleaned;
    }
}
