package ru.clinic.repairs.gateway.config;

import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;
import ru.clinic.repairs.common.RequestIds;

import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeoutException;

/**
 * Maps repair-route upstream connectivity failures to the desk-facing 502 JSON shape.
 */
@Component
@Order(-2)
public class ClinicUpstreamErrorWebExceptionHandler implements WebExceptionHandler {

    private final WebExceptionHandler delegate;

    public ClinicUpstreamErrorWebExceptionHandler(
            @Lazy @Qualifier("errorWebExceptionHandler") @Autowired WebExceptionHandler delegate) {
        this.delegate = delegate;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        if (!exchange.getRequest().getPath().value().startsWith("/api/repairs")
                || !isUpstreamUnavailable(ex)) {
            return delegate.handle(exchange, ex);
        }
        String requestId = exchange.getResponse().getHeaders().getFirst(RequestIds.HEADER);
        if (requestId == null || requestId.isBlank()) {
            requestId = "";
        }
        String body = "{\"error\":\"BAD_GATEWAY\",\"message\":\"Сервис заявок не ответил вовремя. "
                + "Если создавали заявку, повторите запрос с тем же Idempotency-Key. "
                + "Если меняли статус, откройте заявку и проверьте, успел ли статус сохраниться.\","
                + "\"requestId\":\"" + requestId + "\"}";
        exchange.getResponse().setStatusCode(HttpStatus.BAD_GATEWAY);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    static boolean isUpstreamUnavailable(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof ConnectException
                    || current instanceof TimeoutException
                    || current.getClass().getSimpleName().contains("ConnectTimeout")
                    || current.getClass().getSimpleName().contains("ReadTimeout")
                    || current.getClass().getName().contains("TimeoutException")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}