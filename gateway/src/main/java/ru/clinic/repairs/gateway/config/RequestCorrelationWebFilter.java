package ru.clinic.repairs.gateway.config;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Scope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import ru.clinic.repairs.common.RequestIds;
import ru.clinic.repairs.common.TraceContext;
import ru.clinic.repairs.common.TraceExport;

import jakarta.annotation.PostConstruct;

@Component
@org.springframework.core.annotation.Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestCorrelationWebFilter implements WebFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestCorrelationWebFilter.class);

    private final String serviceName;
    private final String tracesEndpoint;

    public RequestCorrelationWebFilter(
            @Value("${spring.application.name:gateway}") String serviceName,
            @Value("${clinic.otlp-traces-endpoint:}") String tracesEndpoint) {
        this.serviceName = serviceName;
        this.tracesEndpoint = tracesEndpoint;
    }

    @PostConstruct
    void initTracing() {
        TraceExport.install(serviceName, tracesEndpoint);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String path = exchange.getRequest().getPath().value();
        boolean probe = "/livez".equals(path) || "/readyz".equals(path);
        String requestId = RequestIds.normalize(exchange.getRequest().getHeaders().getOrEmpty(RequestIds.HEADER));
        TraceContext.Parsed incoming = TraceContext.parse(
                exchange.getRequest().getHeaders().getFirst(TraceContext.HEADER));
        Span span = probe ? null : serverSpan(exchange, incoming);
        String traceId = idOrNewTrace(span, incoming);
        String spanId = idOrNewSpan(span);
        String parentSpanId = incoming == null ? "" : incoming.spanId();

        exchange.getResponse().getHeaders().set(RequestIds.HEADER, requestId);
        exchange.getResponse().getHeaders().set(TraceContext.HEADER, TraceContext.format(traceId, spanId));

        Scope scope = span == null ? null : span.makeCurrent();
        putMdc(requestId, traceId, spanId, parentSpanId);
        return chain.filter(exchange)
                .doOnSuccess(ignored -> {
                    if (!probe) {
                        int status = exchange.getResponse().getStatusCode() == null
                                ? 0
                                : exchange.getResponse().getStatusCode().value();
                        log.info("{} {} -> {}", exchange.getRequest().getMethod(), path, status);
                    }
                    if (span != null && exchange.getResponse().getStatusCode() != null) {
                        span.setAttribute("http.response.status_code",
                                exchange.getResponse().getStatusCode().value());
                    }
                })
                .doOnError(ex -> markError(span, ex))
                .doFinally(signal -> cleanup(scope, span));
    }

    private static void putMdc(String requestId, String traceId, String spanId, String parentSpanId) {
        MDC.put("requestId", requestId);
        MDC.put("traceId", traceId);
        MDC.put("spanId", spanId);
        if (!parentSpanId.isEmpty()) {
            MDC.put("parentSpanId", parentSpanId);
        }
    }

    private static void cleanup(Scope scope, Span span) {
        MDC.clear();
        if (scope != null) {
            scope.close();
        }
        if (span != null) {
            span.end();
        }
    }

    private static Span serverSpan(ServerWebExchange exchange, TraceContext.Parsed incoming) {
        try {
            String path = exchange.getRequest().getPath().value();
            return TraceExport.startServer(exchange.getRequest().getMethod() + " " + path, incoming);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String idOrNewTrace(Span span, TraceContext.Parsed incoming) {
        if (span != null && span.getSpanContext().isValid()) {
            return span.getSpanContext().getTraceId();
        }
        return incoming == null ? TraceContext.newTraceId() : incoming.traceId();
    }

    private static String idOrNewSpan(Span span) {
        if (span != null && span.getSpanContext().isValid()) {
            return span.getSpanContext().getSpanId();
        }
        return TraceContext.newSpanId();
    }

    private static void markError(Span span, Throwable ex) {
        if (span == null) {
            return;
        }
        span.recordException(ex);
        span.setStatus(StatusCode.ERROR);
    }
}