package ru.clinic.repairs.gateway.config;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.net.ConnectException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class ClinicUpstreamErrorWebExceptionHandlerTest {

    @Test
    void mapsRepairRouteConnectFailureToDeskFacing502() {
        WebExceptionHandler fallback = Mockito.mock(WebExceptionHandler.class);
        Mockito.when(fallback.handle(Mockito.any(), Mockito.any())).thenReturn(Mono.empty());
        var handler = new ClinicUpstreamErrorWebExceptionHandler(fallback);
        var exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/repairs").build());
        exchange.getResponse().getHeaders().set("X-Request-ID", "req-1");

        StepVerifier.create(handler.handle(exchange, new ConnectException("refused")))
                .verifyComplete();

        assertThat(exchange.getResponse().getStatusCode().value()).isEqualTo(502);
        DataBuffer buffer = exchange.getResponse().getBody().blockFirst();
        assertThat(buffer).isNotNull();
        String json = buffer.toString(StandardCharsets.UTF_8);
        assertThat(json).contains("BAD_GATEWAY").contains("req-1");
    }

    @Test
    void detectsNestedTimeoutCause() {
        assertThat(ClinicUpstreamErrorWebExceptionHandler.isUpstreamUnavailable(
                new RuntimeException("wrap", new java.util.concurrent.TimeoutException()))).isTrue();
    }
}