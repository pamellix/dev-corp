package ru.clinic.repairs.notify;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "clinic")
public record NotifyProperties(String serviceToken, Duration firstDelay) {

    public NotifyProperties {
        if (serviceToken == null || serviceToken.isBlank()) {
            throw new IllegalStateException("Нужен clinic.service-token");
        }
        if (firstDelay == null || firstDelay.isNegative()) {
            throw new IllegalStateException("Нужна неотрицательная clinic.first-delay");
        }
    }
}
