package ru.clinic.repairs.repair.app;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import ru.clinic.repairs.repair.config.RepairProperties;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Component
public class NotifyClient {

    private final RestClient client;
    private final NotifyRetry retry;
    private final NotifyProtection protection;

    public NotifyClient(
            RestClient notifyRestClient, RepairProperties properties, RepairMetrics metrics, NotifyProtection protection) {
        this.client = notifyRestClient;
        this.protection = protection;
        this.retry = new NotifyRetry(
                properties.retryWait(),
                properties.retryMaxWait(),
                properties.retryJitter(),
                properties.retryBudget(),
                properties.retryReserve(),
                properties.attemptAllowance(),
                metrics);
    }

    public NotifyOutcome send(UUID repairId, String equipment) {
        return protection.execute(() -> retry.run(() -> once(repairId, equipment)));
    }

    private NotifyOutcome once(UUID repairId, String equipment) {
        try {
            client.post()
                    .uri("/api/notifications")
                    .header("Idempotency-Key", repairId.toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "repairId", repairId.toString(),
                            "equipment", equipment,
                            "text", "Согласована заявка: " + equipment))
                    .retrieve()
                    .toBodilessEntity();
            return NotifyOutcome.ok();
        } catch (RestClientResponseException ex) {
            int code = ex.getStatusCode().value();
            boolean temporary = code == 429 || code == 502 || code == 503 || code == 504;
            Optional<Duration> retryAfter = code == 429 ? parseRetryAfter(ex) : Optional.empty();
            throw new NotifyCallException("ответ " + code, temporary, retryAfter);
        } catch (ResourceAccessException ex) {
            throw new NotifyCallException("нет ответа сервиса уведомлений", true);
        }
    }

    private static Optional<Duration> parseRetryAfter(RestClientResponseException ex) {
        String header = ex.getResponseHeaders() == null
                ? null
                : ex.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER);
        if (header == null || header.isBlank()) {
            return Optional.empty();
        }
        try {
            long seconds = Long.parseLong(header.trim());
            return Optional.of(Duration.ofSeconds(Math.max(0, seconds)));
        } catch (NumberFormatException ignored) {
            try {
                Instant until = Instant.parse(header.trim());
                Duration delta = Duration.between(Instant.now(), until);
                return delta.isNegative() ? Optional.empty() : Optional.of(delta);
            } catch (DateTimeParseException ignoredAgain) {
                return Optional.empty();
            }
        }
    }
}