package ru.clinic.repairs.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayRoutesTest {

    @Autowired
    RouteDefinitionLocator routes;

    @Test
    void repairsRouteUsesTokenRelay() {
        Flux<RouteDefinition> flux = routes.getRouteDefinitions();
        StepVerifier.create(flux.collectList())
                .assertNext(definitions -> {
                    RouteDefinition repairs = definitions.stream()
                            .filter(route -> "repairs".equals(route.getId()))
                            .findFirst()
                            .orElseThrow();
                    assertThat(repairs.getUri().toString()).contains("127.0.0.1");
                    List<String> filters = repairs.getFilters().stream()
                            .map(filter -> filter.getName() + "=" + filter.getArgs())
                            .toList();
                    assertThat(filters).anyMatch(value -> value.startsWith("TokenRelay"));
                    assertThat(repairs.getPredicates().toString()).contains("/api/repairs");
                })
                .verifyComplete();
    }
}