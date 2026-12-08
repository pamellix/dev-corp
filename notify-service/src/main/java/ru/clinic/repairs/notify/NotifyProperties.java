package ru.clinic.repairs.notify;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "clinic")
public record NotifyProperties(Duration firstDelay) {

    public NotifyProperties {
        if (firstDelay == null || firstDelay.isNegative()) {
            throw new IllegalStateException("Нужна неотрицательная clinic.first-delay");
        }
    }
}