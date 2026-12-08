package ru.clinic.repairs.repair.app;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.clinic.repairs.repair.domain.RepairStatus;
import ru.clinic.repairs.repair.persistence.RepairRequestEntity;
import ru.clinic.repairs.repair.persistence.RepairRequestRepository;

import java.time.Instant;
import java.util.List;

@Component
@ConditionalOnProperty(name = "clinic.notification-delivery.enabled", havingValue = "true", matchIfMissing = true)
public class NotificationDeliveryRelay {

    private static final Logger log = LoggerFactory.getLogger(NotificationDeliveryRelay.class);
    private static final String PENDING = "PENDING";
    private static final String SENT = "SENT";

    private final RepairRequestRepository requests;
    private final NotifyClient notifyClient;

    public NotificationDeliveryRelay(RepairRequestRepository requests, NotifyClient notifyClient) {
        this.requests = requests;
        this.notifyClient = notifyClient;
    }

    @Scheduled(fixedDelayString = "${clinic.notification-delivery.delay:1000}")
    @Transactional
    public void deliverPending() {
        List<RepairRequestEntity> pending =
                requests.findTop50ByStatusAndNotificationStateOrderByUpdatedAtAsc(RepairStatus.APPROVED, PENDING);
        for (RepairRequestEntity entity : pending) {
            NotifyOutcome outcome;
            try {
                outcome = notifyClient.send(entity.getId(), entity.getEquipment());
            } catch (RuntimeException ex) {
                log.warn("notification_delivery_failed repairId={}", entity.getId(), ex);
                continue;
            }
            if (!outcome.delivered()) {
                continue;
            }
            entity.setNotificationState(SENT);
            entity.setUpdatedAt(Instant.now());
            requests.save(entity);
        }
    }
}