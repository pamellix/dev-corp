package ru.clinic.repairs.repair;

import org.junit.jupiter.api.Test;
import ru.clinic.repairs.repair.app.NotifyCallException;
import ru.clinic.repairs.repair.app.NotifyOutcome;
import ru.clinic.repairs.repair.app.NotifyRetry;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotifyRetryTest {

    @Test
    void retriesTemporaryFailureOnce() {
        AtomicInteger calls = new AtomicInteger();
        NotifyRetry retry = new NotifyRetry(Duration.ofMillis(1), Duration.ofSeconds(2));
        NotifyOutcome outcome = retry.run(() -> {
            if (calls.incrementAndGet() == 1) {
                throw new NotifyCallException("нет ответа сервиса уведомлений", true);
            }
            return NotifyOutcome.ok();
        });
        assertTrue(outcome.delivered());
        assertEquals(2, calls.get());
    }

    @Test
    void doesNotRetryPermanentFailure() {
        AtomicInteger calls = new AtomicInteger();
        NotifyRetry retry = new NotifyRetry(Duration.ofMillis(1), Duration.ofSeconds(2));
        NotifyCallException error = assertThrows(NotifyCallException.class, () -> retry.run(() -> {
            calls.incrementAndGet();
            throw new NotifyCallException("ответ 500", false);
        }));
        assertEquals("ответ 500", error.getMessage());
        assertEquals(1, calls.get());
    }

    @Test
    void skipsRetryWhenBudgetIsSmallerThanWait() {
        AtomicInteger calls = new AtomicInteger();
        NotifyRetry retry = new NotifyRetry(Duration.ofSeconds(5), Duration.ofMillis(1));
        assertThrows(NotifyCallException.class, () -> retry.run(() -> {
            calls.incrementAndGet();
            throw new NotifyCallException("нет ответа сервиса уведомлений", true);
        }));
        assertEquals(1, calls.get());
    }
}
