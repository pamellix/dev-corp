package ru.clinic.repairs.notify;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.clinic.repairs.notify.NotifyMessages.NotifyRequest;
import ru.clinic.repairs.notify.NotifyMessages.NotifyResponse;

import java.sql.Timestamp;
import java.time.Instant;

@Service
public class NotifyService {

    private static final Logger log = LoggerFactory.getLogger(NotifyService.class);

    private final NotifyProperties properties;
    private final JdbcTemplate jdbc;

    public NotifyService(NotifyProperties properties, JdbcTemplate jdbc) {
        this.properties = properties;
        this.jdbc = jdbc;
    }

    @Transactional(noRollbackFor = DuplicateKeyException.class)
    public NotifyResponse accept(String key, NotifyRequest request) {
        if (exists(key)) {
            return new NotifyResponse("ACCEPTED", true);
        }
        try {
            jdbc.update(
                    """
                    INSERT INTO notify.notification_idempotency (idempotency_key, repair_id, accepted_at)
                    VALUES (?, ?, ?)
                    """,
                    key,
                    request.repairId(),
                    Timestamp.from(Instant.now()));
        } catch (DuplicateKeyException ex) {
            return new NotifyResponse("ACCEPTED", true);
        }
        if (!properties.firstDelay().isZero()) {
            try {
                Thread.sleep(properties.firstDelay().toMillis());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
        log.info("уведомление принято, ключ {}, оборудование {}", key, request.equipment());
        return new NotifyResponse("ACCEPTED", false);
    }

    private boolean exists(String key) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notify.notification_idempotency WHERE idempotency_key = ?",
                Integer.class,
                key);
        return count != null && count > 0;
    }
}