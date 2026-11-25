package ru.clinic.repairs.repair.app;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import ru.clinic.repairs.repair.domain.RepairStatus;

/**
 * Счётчики с маленьким набором меток.
 * Номер заявки сюда не кладём: у каждой заявки свой id, и хранилище метрик раздуется.
 */
@Component
public class RepairMetrics {

    private final MeterRegistry registry;

    public RepairMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void created() {
        registry.counter("clinic.repairs.opened").increment();
    }

    public void transition(RepairStatus to) {
        registry.counter("clinic.repairs.transitions", "to", to.name()).increment();
    }

    public void notifyResult(String result) {
        registry.counter("clinic.notify.calls", "result", result).increment();
    }
}
