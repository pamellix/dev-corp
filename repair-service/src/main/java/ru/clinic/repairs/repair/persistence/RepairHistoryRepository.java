package ru.clinic.repairs.repair.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RepairHistoryRepository extends JpaRepository<RepairHistoryEntity, Long> {

    List<RepairHistoryEntity> findByRequestIdOrderByCreatedAtAsc(UUID requestId);
}
