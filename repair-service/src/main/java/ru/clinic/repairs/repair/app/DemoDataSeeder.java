package ru.clinic.repairs.repair.app;

import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.clinic.repairs.repair.domain.RepairStatus;
import ru.clinic.repairs.repair.persistence.OpenEquipmentEntity;
import ru.clinic.repairs.repair.persistence.OpenEquipmentRepository;
import ru.clinic.repairs.repair.persistence.RepairHistoryEntity;
import ru.clinic.repairs.repair.persistence.RepairHistoryRepository;
import ru.clinic.repairs.repair.persistence.RepairRequestEntity;
import ru.clinic.repairs.repair.persistence.RepairRequestRepository;

import java.time.Instant;
import java.util.UUID;

/** Две заявки, чтобы список не был пустым до первого ручного запроса. */
@Component
@ConditionalOnProperty(name = "clinic.seed", havingValue = "true", matchIfMissing = true)
public class DemoDataSeeder implements CommandLineRunner {

    private final RepairRequestRepository requests;
    private final RepairHistoryRepository history;
    private final OpenEquipmentRepository openEquipment;

    public DemoDataSeeder(
            RepairRequestRepository requests,
            RepairHistoryRepository history,
            OpenEquipmentRepository openEquipment) {
        this.requests = requests;
        this.history = history;
        this.openEquipment = openEquipment;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (requests.count() > 0) {
            return;
        }
        Instant printerAt = Instant.parse("2026-11-19T09:00:00Z");
        Instant autoclaveAt = Instant.parse("2026-11-18T09:00:00Z");
        save(new Sample(
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                "REP-1000",
                "Филиал на Ленина",
                "Принтер регистратуры",
                "Не печатает талоны",
                "Регистратура",
                RepairStatus.SUBMITTED,
                null,
                printerAt,
                null));
        save(new Sample(
                UUID.fromString("10000000-0000-0000-0000-000000000002"),
                "REP-1001",
                "Филиал на Мира",
                "Автоклав",
                "Не держит температуру",
                "Стерилизационная",
                RepairStatus.APPROVED,
                "Нужен для стерилизации",
                autoclaveAt,
                "lead"));
    }

    private void save(Sample sample) {
        RepairRequestEntity entity = new RepairRequestEntity();
        entity.setId(sample.id());
        entity.setRequestNumber(sample.number());
        entity.setClinic(sample.clinic());
        entity.setEquipment(sample.equipment());
        entity.setDescription(sample.description());
        entity.setLocation(sample.location());
        entity.setStatus(sample.status());
        entity.setCreatedBy("receptionist");
        entity.setDecisionComment(sample.comment());
        entity.setCreatedAt(sample.createdAt());
        entity.setUpdatedAt(sample.status() == RepairStatus.SUBMITTED
                ? sample.createdAt()
                : sample.createdAt().plusSeconds(3600));
        requests.save(entity);
        history.save(line(sample.id(), null, RepairStatus.SUBMITTED, "receptionist", null, sample.createdAt()));
        if (sample.status() != RepairStatus.SUBMITTED) {
            history.save(line(
                    sample.id(),
                    RepairStatus.SUBMITTED,
                    sample.status(),
                    sample.actor(),
                    sample.comment(),
                    sample.createdAt().plusSeconds(3600)));
        }
        OpenEquipmentEntity slot = new OpenEquipmentEntity();
        slot.setClinic(sample.clinic());
        slot.setEquipment(sample.equipment());
        slot.setRequestId(sample.id());
        openEquipment.save(slot);
    }

    private static RepairHistoryEntity line(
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

    private record Sample(
            UUID id,
            String number,
            String clinic,
            String equipment,
            String description,
            String location,
            RepairStatus status,
            String comment,
            Instant createdAt,
            String actor) {
    }
}
