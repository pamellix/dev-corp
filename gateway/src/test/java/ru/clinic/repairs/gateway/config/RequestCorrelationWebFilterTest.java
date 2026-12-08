package ru.clinic.repairs.gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import ru.clinic.repairs.common.RequestIds;
import ru.clinic.repairs.common.TraceContext;

import static org.assertj.core.api.Assertions.assertThat;

class RequestCorrelationWebFilterTest {

    @Test
    void addsRequestAndTraceResponseHeaders() {
        var filter = new RequestCorrelationWebFilter("gateway", "");
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/csrf").build());
        WebFilterChain chain = serverWebExchange -> Mono.empty();

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertThat(exchange.getResponse().getHeaders().getFirst(RequestIds.HEADER)).isNotBlank();
        assertThat(exchange.getResponse().getHeaders().getFirst(TraceContext.HEADER)).contains("-");
    }
}