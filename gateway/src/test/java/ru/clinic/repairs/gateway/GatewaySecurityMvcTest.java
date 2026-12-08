package ru.clinic.repairs.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewaySecurityMvcTest {

    @LocalServerPort
    int port;

    @Test
    void readyzIsOpen() {
        ResponseEntity<String> response = exchange("GET", "/readyz", null, null);
        assertThat(response.getStatusCode().value()).isIn(200, 503);
        assertThat(response.getBody()).contains("status");
    }

    @Test
    void csrfEndpointIsOpen() {
        ResponseEntity<String> response = exchange("GET", "/api/csrf", null, null);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"token\"");
    }

    @Test
    void repairsRequireAuthentication() {
        ResponseEntity<String> response = exchange("GET", "/api/repairs", null, null);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).contains("UNAUTHORIZED");
    }

    @Test
    void repairsRequireCsrfOnMutations() {
        ResponseEntity<String> response = exchange(
                "POST",
                "/api/repairs",
                "{\"clinic\":\"a\",\"equipment\":\"b\",\"description\":\"c\"}",
                "00000000-0000-0000-0000-000000000001");
        assertThat(response.getStatusCode().value()).isIn(401, 403);
    }

    private ResponseEntity<String> exchange(String method, String path, String body, String idempotencyKey) {
        RestClient.RequestBodySpec spec = RestClient.create(baseUrl())
                .method(org.springframework.http.HttpMethod.valueOf(method))
                .uri(path)
                .headers(headers -> {
                    headers.setAccept(List.of(MediaType.APPLICATION_JSON));
                    if (idempotencyKey != null) {
                        headers.set("Idempotency-Key", idempotencyKey);
                    }
                    if (body != null) {
                        headers.setContentType(MediaType.APPLICATION_JSON);
                    }
                });
        if (body != null) {
            spec.body(body);
        }
        return spec.exchange((request, response) -> ResponseEntity
                .status(response.getStatusCode())
                .body(response.bodyTo(String.class)));
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + port;
    }
}