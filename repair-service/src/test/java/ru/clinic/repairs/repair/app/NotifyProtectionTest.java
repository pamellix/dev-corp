package ru.clinic.repairs.repair.app;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import ru.clinic.repairs.repair.config.ResilienceProperties;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotifyProtectionTest {

    @Test
    void opensCircuitAfterFailuresAndRecoversThroughHalfOpen() throws Exception {
        ResilienceProperties settings = fastSettings();
        RepairMetrics metrics = new RepairMetrics(new SimpleMeterRegistry());
        NotifyProtection protection = new NotifyProtection(settings, metrics);
        CircuitBreaker breaker = protection.circuitBreaker();
        for (int i = 0; i < 5; i++) {
            assertThrows(NotifyCallException.class, () -> protection.execute(() -> {
                throw new NotifyCallException("ответ 503", true);
            }));
        }
        assertEquals(CircuitBreaker.State.OPEN, breaker.getState());
        NotifyRejectedException open = assertThrows(NotifyRejectedException.class, () ->
                protection.execute(() -> NotifyOutcome.ok()));
        assertEquals(NotifyRejectReason.CIRCUIT_OPEN, open.reason());

        Thread.sleep(settings.openWait().toMillis() + 20);
        AtomicBoolean called = new AtomicBoolean();
        protection.execute(() -> {
            called.set(true);
            return NotifyOutcome.ok();
        });
        assertTrue(called.get());
        protection.execute(() -> NotifyOutcome.ok());
        assertEquals(CircuitBreaker.State.CLOSED, breaker.getState());
    }

    @Test
    void rejectsWhenBulkheadIsFull() throws Exception {
        ResilienceProperties settings = new ResilienceProperties(
                10, 5, 50, Duration.ofSeconds(30), 2, 1, 100, Duration.ofSeconds(1));
        RepairMetrics metrics = new RepairMetrics(new SimpleMeterRegistry());
        NotifyProtection protection = new NotifyProtection(settings, metrics);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> holder = pool.submit(() -> {
                try {
                    return protection.execute(() -> {
                        started.countDown();
                        try {
                            release.await(2, TimeUnit.SECONDS);
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                        }
                        return NotifyOutcome.ok();
                    });
                } catch (RuntimeException ex) {
                    throw ex;
                }
            });
            assertTrue(started.await(2, TimeUnit.SECONDS));
            NotifyRejectedException rejected = assertThrows(NotifyRejectedException.class, () ->
                    protection.execute(() -> NotifyOutcome.ok()));
            assertEquals(NotifyRejectReason.CAPACITY_LIMIT, rejected.reason());
            release.countDown();
            holder.get(2, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void rejectsWhenRateLimited() {
        ResilienceProperties settings = new ResilienceProperties(
                10, 5, 50, Duration.ofSeconds(30), 2, 4, 1, Duration.ofSeconds(60));
        RepairMetrics metrics = new RepairMetrics(new SimpleMeterRegistry());
        NotifyProtection protection = new NotifyProtection(settings, metrics);
        protection.execute(() -> NotifyOutcome.ok());
        NotifyRejectedException rejected = assertThrows(NotifyRejectedException.class, () ->
                protection.execute(() -> NotifyOutcome.ok()));
        assertEquals(NotifyRejectReason.RATE_LIMIT, rejected.reason());
    }

    @Test
    void permanentClientErrorsDoNotTripBreaker() {
        ResilienceProperties settings = fastSettings();
        RepairMetrics metrics = new RepairMetrics(new SimpleMeterRegistry());
        NotifyProtection protection = new NotifyProtection(settings, metrics);
        AtomicInteger calls = new AtomicInteger();
        for (int i = 0; i < 6; i++) {
            assertThrows(NotifyCallException.class, () -> protection.execute(() -> {
                calls.incrementAndGet();
                throw new NotifyCallException("ответ 401", false);
            }));
        }
        assertEquals(6, calls.get());
        assertEquals(CircuitBreaker.State.CLOSED, protection.circuitBreaker().getState());
    }

    private static ResilienceProperties fastSettings() {
        return new ResilienceProperties(
                10, 5, 50, Duration.ofMillis(50), 2, 4, 10_000, Duration.ofSeconds(1));
    }
}