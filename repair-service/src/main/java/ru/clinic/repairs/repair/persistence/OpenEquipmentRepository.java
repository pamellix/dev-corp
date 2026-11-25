package ru.clinic.repairs.repair.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface OpenEquipmentRepository extends JpaRepository<OpenEquipmentEntity, Long> {

    boolean existsByClinicAndEquipment(String clinic, String equipment);

    void deleteByRequestId(java.util.UUID requestId);
}
