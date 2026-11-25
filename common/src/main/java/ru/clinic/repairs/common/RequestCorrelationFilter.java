package ru.clinic.repairs.common;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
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
        String traceId = incoming == null ? TraceContext.newTraceId() : incoming.traceId();
        String parentSpanId = incoming == null ? "" : incoming.spanId();
        String spanId = TraceContext.newSpanId();

        Map<String, String> previous = MDC.getCopyOfContextMap();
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
        } finally {
            if (!isProbe(request)) {
                log.info("{} {} -> {}", request.getMethod(), request.getRequestURI(), response.getStatus());
            }
            if (previous == null) {
                MDC.clear();
            } else {
                MDC.setContextMap(previous);
            }
        }
    }

    private static boolean isProbe(HttpServletRequest request) {
        String path = request.getRequestURI();
        return "/livez".equals(path) || "/readyz".equals(path);
    }
}
