package ru.clinic.repairs.notify.messaging;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "clinic.notify.messaging.enabled", havingValue = "true", matchIfMissing = true)
public class RepairAuditListener {

    private final RepairAuditService audit;

    public RepairAuditListener(RepairAuditService audit) {
        this.audit = audit;
    }

    @RabbitListener(
            queues = RepairMessagingContract.AUDIT_QUEUE,
            containerFactory = "repairAuditListenerContainerFactory")
    public void consume(Message message) throws Exception {
        audit.record(message);
    }
}