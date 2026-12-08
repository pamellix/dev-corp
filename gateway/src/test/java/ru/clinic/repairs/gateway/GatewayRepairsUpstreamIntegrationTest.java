package ru.clinic.repairs.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(
        classes = GatewayApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.session.store-type=none")
@Import(GatewayRepairsUpstreamIntegrationTest.OpenSecurity.class)
class GatewayRepairsUpstreamIntegrationTest {

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void deadRepairUpstream(DynamicPropertyRegistry registry) {
        registry.add("CLINIC_REPAIR_URL", () -> "http://127.0.0.1:9");
    }

    @Test
    void unavailableRepairUpstreamReturnsDeskFacing502() {
        WebTestClient client = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
        client.get()
                .uri("/api/repairs")
                .accept(MediaType.APPLICATION_JSON)
                .exchange()
                .expectStatus().isEqualTo(502)
                .expectBody()
                .jsonPath("$.error").isEqualTo("BAD_GATEWAY")
                .jsonPath("$.requestId").exists();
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