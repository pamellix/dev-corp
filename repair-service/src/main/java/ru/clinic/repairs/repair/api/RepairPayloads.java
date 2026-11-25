package ru.clinic.repairs.repair.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import ru.clinic.repairs.repair.domain.RepairStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class RepairPayloads {

    private RepairPayloads() {
    }

    public record CreateRepairRequest(
            @NotBlank @Size(max = 120) String clinic,
            @NotBlank @Size(max = 120) String equipment,
            @NotBlank @Size(max = 500) String description,
            @Size(max = 120) String location) {
    }

    public record TransitionRequest(
            @NotNull RepairStatus to,
            @Size(max = 500) String comment) {
    }

    public record HistoryLine(RepairStatus from, RepairStatus to, String actor, String comment, Instant at) {
    }

    public record RepairResponse(
            UUID id,
            String number,
            String clinic,
            String equipment,
            String description,
            String location,
            RepairStatus status,
            String statusTitle,
            String createdBy,
            String decisionComment,
            String notificationState,
            List<RepairStatus> allowedActions,
            List<HistoryLine> history,
            Instant createdAt,
            Instant updatedAt) {
    }

    public record Created(RepairResponse response, boolean replayed) {
    }
}
