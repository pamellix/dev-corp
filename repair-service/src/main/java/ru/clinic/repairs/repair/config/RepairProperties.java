package ru.clinic.repairs.repair.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "clinic")
public record RepairProperties(
        String notifyUrl,
        Duration connectTimeout,
        Duration readTimeout,
        Duration retryBudget,
        Duration retryWait,
        Duration retryReserve,
        Duration retryMaxWait,
        double retryJitter,
        boolean seed) {

    public RepairProperties {
        if (notifyUrl == null || notifyUrl.isBlank()) {
            throw new IllegalStateException("Нужен clinic.notify-url");
        }
        if (connectTimeout == null || readTimeout == null || retryBudget == null || retryWait == null) {
            throw new IllegalStateException("Нужны таймауты clinic.*");
        }
        if (retryReserve == null) {
            retryReserve = Duration.ofMillis(100);
        }
        if (retryMaxWait == null) {
            retryMaxWait = Duration.ofSeconds(1);
        }
        if (retryJitter < 0 || retryJitter > 1) {
            throw new IllegalStateException("clinic.retry-jitter должен быть от 0 до 1");
        }
    }

    public Duration attemptAllowance() {
        return connectTimeout.plus(readTimeout);
    }
}