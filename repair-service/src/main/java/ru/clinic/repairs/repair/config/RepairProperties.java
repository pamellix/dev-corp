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
        boolean seed) {

    public RepairProperties {
        if (notifyUrl == null || notifyUrl.isBlank()) {
            throw new IllegalStateException("Нужен clinic.notify-url");
        }
        if (connectTimeout == null || readTimeout == null || retryBudget == null || retryWait == null) {
            throw new IllegalStateException("Нужны таймауты clinic.*");
        }
    }
}