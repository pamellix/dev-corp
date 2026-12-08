package ru.clinic.repairs.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "clinic")
public record GatewayProperties(
        String repairUrl,
        Duration connectTimeout,
        Duration readTimeout) {

    public GatewayProperties {
        if (repairUrl == null || repairUrl.isBlank()) {
            throw new IllegalStateException("Нужен clinic.repair-url");
        }
        if (connectTimeout == null || readTimeout == null) {
            throw new IllegalStateException("Нужны таймауты clinic.*");
        }
    }
}
