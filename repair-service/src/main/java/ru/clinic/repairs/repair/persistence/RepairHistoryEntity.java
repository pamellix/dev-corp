package ru.clinic.repairs.repair.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import ru.clinic.repairs.repair.domain.RepairStatus;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "repair_history")
public class RepairHistoryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_id", nullable = false, columnDefinition = "uuid")
    private UUID requestId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 32)
    private RepairStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", length = 32, nullable = false)
    private RepairStatus toStatus;

    @Column(name = "actor", length = 64, nullable = false)
    private String actor;

    @Column(name = "comment", length = 500)
    private String comment;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public Long getId() {
        return id;
    }

    public UUID getRequestId() {
        return requestId;
    }

    public void setRequestId(UUID requestId) {
        this.requestId = requestId;
    }

    public RepairStatus getFromStatus() {
        return fromStatus;
    }

    public void setFromStatus(RepairStatus fromStatus) {
        this.fromStatus = fromStatus;
    }

    public RepairStatus getToStatus() {
        return toStatus;
    }

    public void setToStatus(RepairStatus toStatus) {
        this.toStatus = toStatus;
    }

    public String getActor() {
        return actor;
    }

    public void setActor(String actor) {
        this.actor = actor;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
