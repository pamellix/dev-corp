package ru.clinic.repairs.repair.domain;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Статус заявки меняется только по этим рёбрам.
 * Перепрыгнуть, например из «подана» сразу в «готово», нельзя:
 * иначе в базе окажется состояние, которого процесс клиники не предусматривает.
 */
public final class RepairWorkflow {

    public record Edge(RepairStatus to, Set<String> roles, boolean commentRequired) {
    }

    private static final Map<RepairStatus, List<Edge>> EDGES = Map.of(
            RepairStatus.SUBMITTED, List.of(
                    new Edge(RepairStatus.APPROVED, Set.of("LEAD"), false),
                    new Edge(RepairStatus.REJECTED, Set.of("LEAD"), true),
                    new Edge(RepairStatus.CANCELLED, Set.of("ADMIN"), true)),
            RepairStatus.APPROVED, List.of(
                    new Edge(RepairStatus.IN_PROGRESS, Set.of("TECHNICIAN"), false),
                    new Edge(RepairStatus.CANCELLED, Set.of("ADMIN"), true)),
            RepairStatus.IN_PROGRESS, List.of(
                    new Edge(RepairStatus.DONE, Set.of("TECHNICIAN"), false)));

    private RepairWorkflow() {
    }

    public static boolean terminal(RepairStatus status) {
        return status == RepairStatus.REJECTED
                || status == RepairStatus.DONE
                || status == RepairStatus.CANCELLED;
    }

    public static List<RepairStatus> allowed(RepairStatus from, String role) {
        return EDGES.getOrDefault(from, List.of()).stream()
                .filter(edge -> edge.roles().contains(role))
                .map(Edge::to)
                .toList();
    }

    public static void check(RepairStatus from, RepairStatus to, String role, String comment) {
        Edge edge = EDGES.getOrDefault(from, List.of()).stream()
                .filter(item -> item.to() == to)
                .findFirst()
                .orElseThrow(() -> new TransitionDenied(
                        "ILLEGAL", "Нельзя перейти из " + from + " в " + to));
        if (!edge.roles().contains(role)) {
            throw new TransitionDenied("ROLE", "Роли " + role + " нельзя перевести заявку в " + to);
        }
        if (edge.commentRequired() && (comment == null || comment.isBlank())) {
            throw new TransitionDenied("COMMENT", "Для этого перехода нужен комментарий");
        }
    }
}
