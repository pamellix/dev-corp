package ru.clinic.repairs.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "clinic")
public record GatewayProperties(
        String repairUrl,
        String repairToken,
        Duration connectTimeout,
        Duration readTimeout) {

    public GatewayProperties {
        if (repairUrl == null || repairUrl.isBlank()) {
            throw new IllegalStateException("Нужен clinic.repair-url");
        }
        if (repairToken == null || repairToken.isBlank()) {
            throw new IllegalStateException("Нужен clinic.repair-token");
        }
        if (connectTimeout == null || readTimeout == null) {
            throw new IllegalStateException("Нужны таймауты clinic.*");
        }
    }
}
