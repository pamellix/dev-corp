package ru.clinic.repairs.repair.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "clinic.resilience")
public record ResilienceProperties(
        int windowSize,
        int minimumCalls,
        int failureThresholdPercent,
        Duration openWait,
        int halfOpenCalls,
        int maxConcurrentCalls,
        int limitForPeriod,
        Duration limitRefreshPeriod) {

    public ResilienceProperties {
        if (windowSize <= 0 || minimumCalls <= 0 || minimumCalls > windowSize) {
            throw new IllegalStateException("clinic.resilience: окно и минимум вызовов заданы неверно");
        }
        if (failureThresholdPercent <= 0 || failureThresholdPercent > 100) {
            throw new IllegalStateException("clinic.resilience: порог ошибок должен быть в (0, 100]");
        }
        if (openWait == null || openWait.isZero() || openWait.isNegative()) {
            throw new IllegalStateException("clinic.resilience: open-wait должен быть положительным");
        }
        if (halfOpenCalls <= 0 || maxConcurrentCalls <= 0 || limitForPeriod <= 0) {
            throw new IllegalStateException("clinic.resilience: пробы, слоты и лимит — положительные целые");
        }
        if (limitRefreshPeriod == null || limitRefreshPeriod.isZero() || limitRefreshPeriod.isNegative()) {
            throw new IllegalStateException("clinic.resilience: limit-refresh-period должен быть положительным");
        }
    }
}