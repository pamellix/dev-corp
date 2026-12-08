package ru.clinic.repairs.repair.app;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ru.clinic.repairs.repair.domain.RepairStatus;
import ru.clinic.repairs.repair.outbox.RepairOutboxEvents;
import ru.clinic.repairs.repair.support.RepairTestJwtDecoder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(
        properties = {
            "clinic.notification-delivery.enabled=true",
            "clinic.outbox.relay.enabled=false",
            "clinic.seed=false"
        })
@Import(RepairTestJwtDecoder.class)
class NotificationDeliveryRelayIntegrationTest {

    @Autowired
    RepairTransactions transactions;

    @Autowired
    NotificationDeliveryRelay deliveryRelay;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    NotifyClient notifyClient;

    @MockitoBean
    RepairOutboxEvents outbox;

    @Test
    void approvedRequestStaysPendingUntilNotifySucceeds() {
        when(notifyClient.send(any(), anyString()))
                .thenReturn(NotifyOutcome.pending("down"))
                .thenReturn(NotifyOutcome.ok());

        var created = transactions.create(
                new ru.clinic.repairs.repair.api.RepairPayloads.CreateRepairRequest(
                        "A", "Equip", "Issue", null),
                "receptionist",
                "RECEPTIONIST",
                UUID.randomUUID().toString());

        var approved = transactions.transition(
                created.response().id(),
                RepairStatus.APPROVED,
                "ok",
                "lead",
                "LEAD");
        assertEquals("PENDING", approved.notificationState());

        deliveryRelay.deliverPending();
        assertEquals("PENDING", jdbc.queryForObject(
                "SELECT notification_state FROM repair_request WHERE id = ?",
                String.class,
                created.response().id()));

        deliveryRelay.deliverPending();
        assertEquals("SENT", jdbc.queryForObject(
                "SELECT notification_state FROM repair_request WHERE id = ?",
                String.class,
                created.response().id()));
        verify(notifyClient, times(2)).send(any(), anyString());
    }
}