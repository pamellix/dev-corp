package ru.clinic.repairs.repair.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
@ConditionalOnProperty(name = "clinic.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int BATCH_SIZE = 50;
    private static final Duration CONFIRM_TIMEOUT = Duration.ofSeconds(5);

    private final JdbcTemplate jdbc;
    private final RabbitTemplate rabbit;

    public OutboxRelay(JdbcTemplate jdbc, @Qualifier("repairOutboxRabbitTemplate") RabbitTemplate rabbit) {
        this.jdbc = jdbc;
        this.rabbit = rabbit;
    }

    @Scheduled(fixedDelayString = "${clinic.outbox.relay-delay:1000}")
    public void publishPending() {
        List<ClaimedEvent> batch = claimReady();
        for (ClaimedEvent event : batch) {
            try {
                publish(event);
                markPublished(event.id());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                log.warn("outbox_publish_interrupted eventId={}", event.id());
                return;
            } catch (Exception ex) {
                log.warn("outbox_publish_failed eventId={} reason={}", event.id(), ex.toString());
            }
        }
    }

    private List<ClaimedEvent> claimReady() {
        return jdbc.execute((ConnectionCallback<List<ClaimedEvent>>) connection -> {
            connection.setAutoCommit(false);
            try (var select = connection.prepareStatement(
                    """
                    SELECT id, routing_key, payload, attempt_count
                    FROM outbox_events
                    WHERE published_at IS NULL AND next_attempt_at <= CURRENT_TIMESTAMP
                    ORDER BY next_attempt_at
                    LIMIT ?
                    FOR UPDATE SKIP LOCKED
                    """)) {
                select.setInt(1, BATCH_SIZE);
                var rows = select.executeQuery();
                var claimed = new java.util.ArrayList<ClaimedEvent>();
                var ids = new java.util.ArrayList<UUID>();
                while (rows.next()) {
                    UUID id = (UUID) rows.getObject(1);
                    claimed.add(new ClaimedEvent(
                            id,
                            rows.getString(2),
                            rows.getString(3),
                            rows.getInt(4) + 1));
                    ids.add(id);
                }
                if (ids.isEmpty()) {
                    connection.commit();
                    return List.of();
                }
                try (var update = connection.prepareStatement(
                        """
                        UPDATE outbox_events
                        SET attempt_count = attempt_count + 1,
                            next_attempt_at = CURRENT_TIMESTAMP + (? || ' seconds')::interval
                        WHERE id = ?
                        """)) {
                    for (ClaimedEvent event : claimed) {
                        update.setString(1, Integer.toString(backoffSeconds(event.nextAttempt())));
                        update.setObject(2, event.id());
                        update.addBatch();
                    }
                    update.executeBatch();
                }
                connection.commit();
                return claimed;
            } catch (RuntimeException ex) {
                connection.rollback();
                throw ex;
            }
        });
    }

    private void publish(ClaimedEvent event) throws Exception {
        byte[] body = event.payload().getBytes(StandardCharsets.UTF_8);
        Message message = MessageBuilder.withBody(body)
                .setContentType("application/json")
                .setMessageId(event.id().toString())
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .build();
        CorrelationData correlation = new CorrelationData(event.id().toString());
        rabbit.send(RepairMessagingContract.EXCHANGE, event.routingKey(), message, correlation);
        var confirm = correlation.getFuture().get(CONFIRM_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        ReturnedMessage returned = correlation.getReturned();
        if (!confirm.isAck() || returned != null) {
            throw new IllegalStateException("Broker did not confirm or unroutable for " + event.id());
        }
    }

    private void markPublished(UUID id) {
        jdbc.update("UPDATE outbox_events SET published_at = CURRENT_TIMESTAMP WHERE id = ? AND published_at IS NULL", id);
    }

    private static int backoffSeconds(int attempt) {
        int capped = Math.min(30, Math.max(1, 1 << Math.min(attempt, 5)));
        return capped;
    }

    private record ClaimedEvent(UUID id, String routingKey, String payload, int nextAttempt) {
    }
}