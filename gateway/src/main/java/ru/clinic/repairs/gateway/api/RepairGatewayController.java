package ru.clinic.repairs.gateway.api;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.slf4j.MDC;
import ru.clinic.repairs.gateway.config.GatewayProperties;

import java.util.UUID;

/**
 * Единственная дверь для сотрудников.
 * Адреса перечислены явно. Адрес сервиса заявок берётся из настройки, не из запроса.
 * Правил статуса здесь нет: их проверяет сервис-владелец.
 */
@RestController
public class RepairGatewayController {

    private static final Logger log = LoggerFactory.getLogger(RepairGatewayController.class);

    private final RestClient repairClient;
    private final GatewayProperties properties;

    public RepairGatewayController(RestClient repairRestClient, GatewayProperties properties) {
        this.repairClient = repairRestClient;
        this.properties = properties;
    }

    @GetMapping("/api/repairs")
    public ResponseEntity<String> list(Authentication authentication, HttpServletRequest request) {
        return call("GET", "/api/repairs", null, authentication, request);
    }

    @GetMapping("/api/repairs/{id}")
    public ResponseEntity<String> one(@PathVariable UUID id, Authentication authentication, HttpServletRequest request) {
        return call("GET", "/api/repairs/" + id, null, authentication, request);
    }

    @PostMapping("/api/repairs")
    public ResponseEntity<String> create(
            @RequestBody String body, Authentication authentication, HttpServletRequest request) {
        String key = request.getHeader("Idempotency-Key");
        if (key == null || key.isBlank()) {
            return json(request, HttpStatus.BAD_REQUEST, "VALIDATION", "Нужен заголовок Idempotency-Key");
        }
        return call("POST", "/api/repairs", body, authentication, request);
    }

    @PostMapping("/api/repairs/{id}/transitions")
    public ResponseEntity<String> transition(
            @PathVariable UUID id, @RequestBody String body, Authentication authentication, HttpServletRequest request) {
        return call("POST", "/api/repairs/" + id + "/transitions", body, authentication, request);
    }

    private ResponseEntity<String> call(
            String method, String path, String body, Authentication authentication, HttpServletRequest request) {
        try {
            RestClient.RequestBodySpec spec = repairClient.method(org.springframework.http.HttpMethod.valueOf(method))
                    .uri(path)
                    .headers(headers -> {
                        headers.setBearerAuth(properties.repairToken());
                        headers.set("X-Actor", authentication.getName());
                        headers.set("X-Actor-Role", role(authentication));
                        String key = request.getHeader("Idempotency-Key");
                        if (key != null && !key.isBlank()) {
                            headers.set("Idempotency-Key", key.trim());
                        }
                    });
            if (body != null) {
                spec.contentType(MediaType.APPLICATION_JSON);
                spec.body(body);
            }
            ResponseEntity<String> upstream = spec.retrieve().toEntity(String.class);
            ResponseEntity.BodyBuilder response = ResponseEntity.status(upstream.getStatusCode())
                    .contentType(MediaType.APPLICATION_JSON);
            String replayed = upstream.getHeaders().getFirst("Idempotency-Replayed");
            if (replayed != null) {
                response.header("Idempotency-Replayed", replayed);
            }
            return response.body(upstream.getBody());
        } catch (RestClientResponseException ex) {
            log.info("сервис заявок ответил {}", ex.getStatusCode().value());
            return ResponseEntity.status(ex.getStatusCode())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(ex.getResponseBodyAsString());
        } catch (ResourceAccessException ex) {
            log.warn("сервис заявок не ответил: {}", ex.getClass().getSimpleName());
            return json(request, HttpStatus.BAD_GATEWAY, "BAD_GATEWAY",
                    "Сервис заявок не ответил вовремя. Если создавали заявку, повторите запрос с тем же Idempotency-Key. Если меняли статус, откройте заявку и проверьте, успел ли статус сохраниться.");
        }
    }

    private static ResponseEntity<String> json(HttpServletRequest request, HttpStatus status, String code, String message) {
        String requestId = MDC.get("requestId");
        if (requestId == null) {
            requestId = "";
        }
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"" + code + "\",\"message\":\"" + message + "\",\"requestId\":\"" + requestId + "\"}");
    }

    private static String role(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> authority.startsWith("ROLE_"))
                .map(authority -> authority.substring("ROLE_".length()))
                .findFirst()
                .orElse("");
    }
}
