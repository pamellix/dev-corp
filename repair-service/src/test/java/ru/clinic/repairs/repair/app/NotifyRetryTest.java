package ru.clinic.repairs.repair.app;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotifyRetryTest {

    private SimpleMeterRegistry registry;
    private RepairMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new RepairMetrics(registry);
    }

    @Test
    void retriesTemporaryFailureOnce() {
        AtomicInteger calls = new AtomicInteger();
        NotifyRetry retry = retry(Duration.ofMillis(1), Duration.ofSeconds(2));
        NotifyOutcome outcome = retry.run(() -> {
            if (calls.incrementAndGet() == 1) {
                throw new NotifyCallException("нет ответа сервиса уведомлений", true);
            }
            return NotifyOutcome.ok();
        });
        assertTrue(outcome.delivered());
        assertEquals(2, calls.get());
        assertEquals(1.0, count("clinic.notify.retries"));
    }

    @Test
    void doesNotRetryPermanentFailure() {
        AtomicInteger calls = new AtomicInteger();
        NotifyRetry retry = retry(Duration.ofMillis(1), Duration.ofSeconds(2));
        NotifyCallException error = assertThrows(NotifyCallException.class, () -> retry.run(() -> {
            calls.incrementAndGet();
            throw new NotifyCallException("ответ 500", false);
        }));
        assertEquals("ответ 500", error.getMessage());
        assertEquals(1, calls.get());
        assertEquals(1.0, count("clinic.notify.operations", "result", "failure"));
    }

    @Test
    void doesNotRetryAuthOrValidationFailures() {
        AtomicInteger calls = new AtomicInteger();
        NotifyRetry retry = retry(Duration.ofMillis(1), Duration.ofSeconds(2));
        assertThrows(NotifyCallException.class, () -> retry.run(() -> {
            calls.incrementAndGet();
            throw new NotifyCallException("ответ 401", false);
        }));
        assertEquals(1, calls.get());
    }

    @Test
    void skipsRetryWhenBudgetIsExhausted() {
        AtomicInteger calls = new AtomicInteger();
        NotifyRetry retry = new NotifyRetry(
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                0,
                Duration.ofMillis(1),
                Duration.ZERO,
                Duration.ZERO,
                metrics);
        assertThrows(NotifyCallException.class, () -> retry.run(() -> {
            calls.incrementAndGet();
            throw new NotifyCallException("нет ответа сервиса уведомлений", true);
        }));
        assertEquals(1, calls.get());
        assertEquals(1.0, count("clinic.notify.operations", "result", "budget_exhausted"));
    }

    private NotifyRetry retry(Duration wait, Duration budget) {
        return new NotifyRetry(wait, Duration.ofSeconds(1), 0, budget, Duration.ofMillis(1), Duration.ZERO, metrics);
    }

    private double count(String name, String... tags) {
        var search = registry.find(name);
        for (int i = 0; i < tags.length; i += 2) {
            search = search.tag(tags[i], tags[i + 1]);
        }
        return search.counter() == null ? 0 : search.counter().count();
    }
}