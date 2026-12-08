package ru.clinic.repairs.common;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Scope;
import org.slf4j.MDC;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;

/**
 * На исходящем вызове оставляет общий номер пути и ставит новый номер куска.
 * Номер куска этого процесса в чужой запрос не копируем.
 */
public final class CorrelationInterceptor implements ClientHttpRequestInterceptor {

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        String requestId = MDC.get("requestId");
        if (requestId != null && !requestId.isBlank()) {
            request.getHeaders().set(RequestIds.HEADER, requestId);
        }
        String path = request.getURI().getRawPath() == null ? "/" : request.getURI().getRawPath();
        Span span = TraceExport.startClient(request.getMethod() + " " + path);
        String traceId = span.getSpanContext().isValid()
                ? span.getSpanContext().getTraceId()
                : traceFromMdc();
        String spanId = span.getSpanContext().isValid()
                ? span.getSpanContext().getSpanId()
                : TraceContext.newSpanId();
        request.getHeaders().set(TraceContext.HEADER, TraceContext.format(traceId, spanId));
        try (Scope ignored = span.makeCurrent()) {
            ClientHttpResponse response = execution.execute(request, body);
            span.setAttribute("http.response.status_code", (long) response.getStatusCode().value());
            return response;
        } catch (IOException ex) {
            span.recordException(ex);
            span.setStatus(StatusCode.ERROR);
            throw ex;
        } finally {
            span.end();
        }
    }

    private static String traceFromMdc() {
        String traceId = MDC.get("traceId");
        if (traceId == null || traceId.isBlank()) {
            return TraceContext.newTraceId();
        }
        return traceId;
    }
}
