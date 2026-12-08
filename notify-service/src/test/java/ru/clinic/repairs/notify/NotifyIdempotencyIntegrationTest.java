package ru.clinic.repairs.notify;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import ru.clinic.repairs.notify.support.NotifyTestJwtDecoder;
import ru.clinic.repairs.notify.NotifyMessages.NotifyRequest;
import ru.clinic.repairs.notify.NotifyMessages.NotifyResponse;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Import(NotifyTestJwtDecoder.class)
class NotifyIdempotencyIntegrationTest {

    @Autowired
    NotifyService notifications;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void duplicateHttpNotificationHasOneRow() {
        String key = UUID.randomUUID().toString();
        UUID repairId = UUID.randomUUID();
        NotifyRequest request = new NotifyRequest(repairId, "Chair", "ok");
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM notify.notification_idempotency", Integer.class);
        NotifyResponse first = notifications.accept(key, request);
        NotifyResponse second = notifications.accept(key, request);
        assertFalse(first.replayed());
        assertTrue(second.replayed());
        assertEquals(before + 1, jdbc.queryForObject("SELECT COUNT(*) FROM notify.notification_idempotency", Integer.class));
    }
}