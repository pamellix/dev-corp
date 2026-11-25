package ru.clinic.repairs.repair.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "clinic")
public record RepairProperties(
        String serviceToken,
        String notifyUrl,
        String notifyToken,
        Duration connectTimeout,
        Duration readTimeout,
        Duration retryBudget,
        Duration retryWait,
        boolean seed) {

    public RepairProperties {
        if (serviceToken == null || serviceToken.isBlank()) {
            throw new IllegalStateException("Нужен clinic.service-token");
        }
        if (notifyUrl == null || notifyUrl.isBlank()) {
            throw new IllegalStateException("Нужен clinic.notify-url");
        }
        if (notifyToken == null || notifyToken.isBlank()) {
            throw new IllegalStateException("Нужен clinic.notify-token");
        }
        if (connectTimeout == null || readTimeout == null || retryBudget == null || retryWait == null) {
            throw new IllegalStateException("Нужны таймауты clinic.*");
        }
    }
}
