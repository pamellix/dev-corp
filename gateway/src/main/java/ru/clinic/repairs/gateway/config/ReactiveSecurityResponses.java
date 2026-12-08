package ru.clinic.repairs.gateway.config;

import org.slf4j.MDC;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.MediaType;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import ru.clinic.repairs.common.RequestIds;

import java.nio.charset.StandardCharsets;

final class ReactiveSecurityResponses {

    private ReactiveSecurityResponses() {
    }

    static Mono<Void> write(ServerWebExchange exchange, int status, String code, String message) {
        String requestId = MDC.get("requestId");
        if (requestId == null || requestId.isBlank()) {
            requestId = exchange.getResponse().getHeaders().getFirst(RequestIds.HEADER);
            if (requestId == null) {
                requestId = "";
            }
        }
        byte[] body = ("{\"error\":\"" + code
                + "\",\"message\":\"" + message
                + "\",\"requestId\":\"" + requestId + "\"}").getBytes(StandardCharsets.UTF_8);
        exchange.getResponse().setStatusCode(org.springframework.http.HttpStatus.valueOf(status));
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(body);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }
}