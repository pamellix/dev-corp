package ru.clinic.repairs.repair.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.util.UUID;

@Entity
@Table(name = "open_equipment", uniqueConstraints = @UniqueConstraint(columnNames = {"clinic", "equipment"}))
public class OpenEquipmentEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "clinic", length = 120, nullable = false)
    private String clinic;

    @Column(name = "equipment", length = 120, nullable = false)
    private String equipment;

    @Column(name = "request_id", nullable = false, columnDefinition = "uuid")
    private UUID requestId;

    public void setClinic(String clinic) {
        this.clinic = clinic;
    }

    public void setEquipment(String equipment) {
        this.equipment = equipment;
    }

    public void setRequestId(UUID requestId) {
        this.requestId = requestId;
    }
}
