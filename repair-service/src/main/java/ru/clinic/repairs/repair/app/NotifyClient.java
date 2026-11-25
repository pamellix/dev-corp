package ru.clinic.repairs.repair.app;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import ru.clinic.repairs.repair.config.RepairProperties;

import java.util.Map;
import java.util.UUID;

@Component
public class NotifyClient {

    private final RestClient client;
    private final RepairProperties properties;
    private final RepairMetrics metrics;
    private final NotifyRetry retry;

    public NotifyClient(RestClient notifyRestClient, RepairProperties properties, RepairMetrics metrics) {
        this.client = notifyRestClient;
        this.properties = properties;
        this.metrics = metrics;
        this.retry = new NotifyRetry(properties.retryWait(), properties.retryBudget());
    }

    public NotifyOutcome send(UUID repairId, String equipment) {
        return retry.run(() -> once(repairId, equipment));
    }

    private NotifyOutcome once(UUID repairId, String equipment) {
        try {
            client.post()
                    .uri("/api/notifications")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.notifyToken())
                    .header("Idempotency-Key", repairId.toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "repairId", repairId.toString(),
                            "equipment", equipment,
                            "text", "Согласована заявка: " + equipment))
                    .retrieve()
                    .toBodilessEntity();
            metrics.notifyResult("success");
            return NotifyOutcome.ok();
        } catch (RestClientResponseException ex) {
            metrics.notifyResult("failure");
            int code = ex.getStatusCode().value();
            boolean temporary = code == 429 || code == 502 || code == 503 || code == 504;
            throw new NotifyCallException("ответ " + code, temporary);
        } catch (ResourceAccessException ex) {
            metrics.notifyResult("failure");
            throw new NotifyCallException("нет ответа сервиса уведомлений", true);
        }
    }
}
