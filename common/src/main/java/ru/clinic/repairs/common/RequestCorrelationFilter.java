package ru.clinic.repairs.common;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Scope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.io.IOException;
import java.util.Collections;
import java.util.Map;

/**
 * Ставит номер запроса и трассу до проверки входа,
 * чтобы отказ по CSRF тоже можно было найти в журнале.
 */
public final class RequestCorrelationFilter implements Filter {

    private static final Logger log = LoggerFactory.getLogger(RequestCorrelationFilter.class);

    @Override
    public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest request = (HttpServletRequest) servletRequest;
        HttpServletResponse response = (HttpServletResponse) servletResponse;

        String requestId = RequestIds.normalize(Collections.list(request.getHeaders(RequestIds.HEADER)));
        TraceContext.Parsed incoming = TraceContext.parse(request.getHeader(TraceContext.HEADER));
        boolean probe = isProbe(request);
        Span span = probe ? null : serverSpan(request, incoming);
        String traceId = idOrNewTrace(span, incoming);
        String spanId = idOrNewSpan(span);
        String parentSpanId = incoming == null ? "" : incoming.spanId();

        Map<String, String> previous = MDC.getCopyOfContextMap();
        Scope scope = span == null ? null : span.makeCurrent();
        try {
            MDC.put("requestId", requestId);
            MDC.put("traceId", traceId);
            MDC.put("spanId", spanId);
            if (!parentSpanId.isEmpty()) {
                MDC.put("parentSpanId", parentSpanId);
            }
            response.setHeader(RequestIds.HEADER, requestId);
            response.setHeader(TraceContext.HEADER, TraceContext.format(traceId, spanId));
            chain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException ex) {
            markError(span, ex);
            throw ex;
        } finally {
            if (!probe) {
                log.info("{} {} -> {}", request.getMethod(), request.getRequestURI(), response.getStatus());
            }
            if (span != null) {
                span.setAttribute("http.response.status_code", (long) response.getStatus());
            }
            if (scope != null) {
                scope.close();
            }
            if (span != null) {
                span.end();
            }
            if (previous == null) {
                MDC.clear();
            } else {
                MDC.setContextMap(previous);
            }
        }
    }

    private static Span serverSpan(HttpServletRequest request, TraceContext.Parsed incoming) {
        try {
            return TraceExport.startServer(request.getMethod() + " " + request.getRequestURI(), incoming);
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

    private static void markError(Span span, Exception ex) {
        if (span == null) {
            return;
        }
        span.recordException(ex);
        span.setStatus(StatusCode.ERROR);
    }

    private static boolean isProbe(HttpServletRequest request) {
        String path = request.getRequestURI();
        return "/livez".equals(path) || "/readyz".equals(path);
    }
}
