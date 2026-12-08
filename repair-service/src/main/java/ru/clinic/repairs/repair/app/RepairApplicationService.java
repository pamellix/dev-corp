package ru.clinic.repairs.repair.app;

import org.springframework.stereotype.Service;
import ru.clinic.repairs.repair.api.RepairPayloads.CreateRepairRequest;
import ru.clinic.repairs.repair.api.RepairPayloads.Created;
import ru.clinic.repairs.repair.api.RepairPayloads.RepairResponse;
import ru.clinic.repairs.repair.domain.RepairStatus;

import java.util.List;
import java.util.UUID;

/** Согласование фиксируется в базе; уведомление и события уходят асинхронно из relay. */
@Service
public class RepairApplicationService {

    private final RepairTransactions transactions;
    private final RepairMetrics metrics;

    public RepairApplicationService(RepairTransactions transactions, RepairMetrics metrics) {
        this.transactions = transactions;
        this.metrics = metrics;
    }

    public Created create(CreateRepairRequest request, String actor, String role, String idempotencyKey) {
        Created created = transactions.create(request, actor, role, idempotencyKey);
        if (!created.replayed()) {
            metrics.created();
        }
        return created;
    }

    public RepairResponse transition(UUID id, RepairStatus to, String comment, String actor, String role) {
        RepairResponse saved = transactions.transition(id, to, comment, actor, role);
        metrics.transition(saved.status());
        return saved;
    }

    public List<RepairResponse> list(String role) {
        return transactions.list(role);
    }

    public RepairResponse get(UUID id, String role) {
        return transactions.get(id, role);
    }
}
