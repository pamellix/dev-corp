package ru.clinic.repairs.repair.app;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import ru.clinic.repairs.repair.domain.RepairStatus;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Счётчики с маленьким набором меток.
 * Номер заявки сюда не кладём: у каждой заявки свой id, и хранилище метрик раздуется.
 */
@Component
public class RepairMetrics implements NotifyRetry.NotifyRetryMetrics {

    private final MeterRegistry registry;
    private final Map<String, AtomicInteger> breakerState = new ConcurrentHashMap<>();
    private final AtomicInteger bulkheadAvailable = new AtomicInteger();

    public RepairMetrics(MeterRegistry registry) {
        this.registry = registry;
        registerBreakerGauge("closed");
        registerBreakerGauge("open");
        registerBreakerGauge("half_open");
        Gauge.builder("clinic.notify.bulkhead.available", bulkheadAvailable, AtomicInteger::get)
                .register(registry);
    }

    public void created() {
        registry.counter("clinic.repairs.opened").increment();
    }

    public void transition(RepairStatus to) {
        registry.counter("clinic.repairs.transitions", "to", to.name()).increment();
    }

    public void notifyResult(String result) {
        notifyOperation(result);
    }

    @Override
    public void attempt(String result) {
        registry.counter("clinic.notify.attempts", "result", result).increment();
    }

    @Override
    public void retry() {
        registry.counter("clinic.notify.retries").increment();
    }

    @Override
    public void operation(String result) {
        registry.counter("clinic.notify.operations", "result", result).increment();
    }

    public void notifyOperation(String result) {
        operation(result);
    }

    public void notifyBreakerTransition() {
        registry.counter("clinic.notify.breaker.transitions").increment();
    }

    public void notifyBreakerState(String activeState) {
        breakerState.forEach((state, value) -> value.set(state.equals(activeState) ? 1 : 0));
    }

    public void notifyBulkheadAvailable(int available) {
        bulkheadAvailable.set(Math.max(0, available));
    }

    private void registerBreakerGauge(String state) {
        AtomicInteger value = new AtomicInteger();
        breakerState.put(state, value);
        Gauge.builder("clinic.notify.breaker.state", value, AtomicInteger::get)
                .tag("state", state)
                .register(registry);
    }
}