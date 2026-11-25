package ru.clinic.repairs.repair.app;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import ru.clinic.repairs.repair.api.RepairPayloads.CreateRepairRequest;
import ru.clinic.repairs.repair.api.RepairPayloads.Created;
import ru.clinic.repairs.repair.api.RepairPayloads.RepairResponse;
import ru.clinic.repairs.repair.domain.RepairStatus;

import java.util.List;
import java.util.UUID;

/**
 * Сначала фиксируем статус в базе, и только потом зовём сервис уведомлений.
 * Если письмо не ушло, согласование не откатываем: заявка уже согласована,
 * а доставка — отдельное дело.
 */
@Service
public class RepairApplicationService {

    private static final Logger log = LoggerFactory.getLogger(RepairApplicationService.class);

    private final RepairTransactions transactions;
    private final NotifyClient notifyClient;
    private final RepairMetrics metrics;

    public RepairApplicationService(
            RepairTransactions transactions, NotifyClient notifyClient, RepairMetrics metrics) {
        this.transactions = transactions;
        this.notifyClient = notifyClient;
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
        if (saved.status() != RepairStatus.APPROVED) {
            return saved;
        }
        NotifyOutcome outcome;
        try {
            outcome = notifyClient.send(saved.id(), saved.equipment());
        } catch (RuntimeException ex) {
            log.error("заявка уже согласована, уведомление не отправилось", ex);
            outcome = NotifyOutcome.pending("сбой клиента уведомлений");
        }
        return transactions.markNotification(saved.id(), outcome.delivered() ? "SENT" : "PENDING", role);
    }

    public List<RepairResponse> list(String role) {
        return transactions.list(role);
    }

    public RepairResponse get(UUID id, String role) {
        return transactions.get(id, role);
    }
}
