package ru.clinic.repairs.gateway;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import ru.clinic.repairs.common.RequestIds;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        classes = GatewayApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.session.store-type=none")
@Import(GatewayRepairsHeaderForwardingTest.OpenSecurity.class)
class GatewayRepairsHeaderForwardingTest {

    static HttpServer repairServer;
    static final AtomicReference<String> idempotency = new AtomicReference<>();
    static final AtomicReference<String> requestId = new AtomicReference<>();

    @LocalServerPort
    int port;

    @BeforeAll
    static void startRepairStub() throws IOException {
        repairServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        repairServer.createContext("/api/repairs", exchange -> {
            idempotency.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
            requestId.set(exchange.getRequestHeaders().getFirst(RequestIds.HEADER));
            byte[] body = "[]".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        repairServer.start();
    }

    @AfterAll
    static void stopRepairStub() {
        if (repairServer != null) {
            repairServer.stop(0);
        }
    }

    @DynamicPropertySource
    static void repairUri(DynamicPropertyRegistry registry) {
        registry.add(
                "CLINIC_REPAIR_URL",
                () -> "http://127.0.0.1:" + repairServer.getAddress().getPort());
    }

    @Test
    void forwardsIdempotencyAndRequestIdToRepairService() {
        WebTestClient client = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
        client.get()
                .uri("/api/repairs")
                .header(RequestIds.HEADER, "00000000-0000-0000-0000-000000000099")
                .header("Idempotency-Key", "00000000-0000-0000-0000-000000000001")
                .exchange()
                .expectStatus().isOk();

        assertThat(idempotency.get()).isEqualTo("00000000-0000-0000-0000-000000000001");
        assertThat(requestId.get()).isNotBlank();
    }

    @Configuration
    static class OpenSecurity {
        @Bean
        @Order(0)
        SecurityWebFilterChain openRoutes(ServerHttpSecurity http) {
            return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
                    .authorizeExchange(exchange -> exchange.anyExchange().permitAll())
                    .build();
        }
    }
}