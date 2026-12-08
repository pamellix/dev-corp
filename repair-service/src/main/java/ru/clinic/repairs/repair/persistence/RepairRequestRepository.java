package ru.clinic.repairs.repair.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.clinic.repairs.repair.domain.RepairStatus;

import java.util.List;
import java.util.UUID;

public interface RepairRequestRepository extends JpaRepository<RepairRequestEntity, UUID> {

    List<RepairRequestEntity> findAllByOrderByCreatedAtDesc();

    List<RepairRequestEntity> findTop50ByStatusAndNotificationStateOrderByUpdatedAtAsc(
            RepairStatus status, String notificationState);
}
