package ru.clinic.repairs.notify;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import ru.clinic.repairs.notify.NotifyMessages.NotifyRequest;
import ru.clinic.repairs.notify.NotifyMessages.NotifyResponse;

import java.util.Map;

@RestController
public class NotifyController {

    private final NotifyService notifications;

    public NotifyController(NotifyService notifications) {
        this.notifications = notifications;
    }

    @PostMapping("/api/notifications")
    @PreAuthorize("hasRole('NOTIFY_CALLER')")
    public ResponseEntity<?> accept(
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody NotifyRequest request) {
        if (key == null || key.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "VALIDATION",
                    "message", "Нужен заголовок Idempotency-Key"));
        }
        if (request == null || request.repairId() == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "VALIDATION",
                    "message", "Нужен идентификатор заявки"));
        }
        NotifyResponse response = notifications.accept(key.trim(), request);
        return ResponseEntity.status(HttpStatus.OK).body(response);
    }
}
