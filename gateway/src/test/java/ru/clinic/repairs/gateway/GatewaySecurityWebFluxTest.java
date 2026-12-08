package ru.clinic.repairs.gateway;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewaySecurityWebFluxTest {

    @LocalServerPort
    int port;

    WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
    }

    @Test
    void readyzIsOpen() {
        webTestClient.get().uri("/readyz")
                .exchange()
                .expectStatus().value(status -> {
                    if (status != 200 && status != 503) {
                        throw new AssertionError("unexpected status " + status);
                    }
                })
                .expectBody()
                .jsonPath("$.status").exists();
    }

    @Test
    void csrfEndpointIsOpen() {
        webTestClient.get().uri("/api/csrf")
                .accept(MediaType.APPLICATION_JSON)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().exists("X-Request-ID")
                .expectBody()
                .jsonPath("$.token").exists();
    }

    @Test
    void repairsRequireAuthentication() {
        webTestClient.get().uri("/api/repairs")
                .accept(MediaType.APPLICATION_JSON)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.error").isEqualTo("UNAUTHORIZED");
    }

    @Test
    void repairsRequireCsrfOnMutations() {
        webTestClient.post().uri("/api/repairs")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"clinic\":\"a\",\"equipment\":\"b\",\"description\":\"c\"}")
                .header("Idempotency-Key", "00000000-0000-0000-0000-000000000001")
                .exchange()
                .expectStatus().value(status -> {
                    if (status != 401 && status != 403) {
                        throw new AssertionError("unexpected status " + status);
                    }
                });
    }
}