package ru.clinic.repairs.common;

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
        String traceId = MDC.get("traceId");
        if (traceId == null || traceId.isBlank()) {
            traceId = TraceContext.newTraceId();
        }
        request.getHeaders().set(TraceContext.HEADER, TraceContext.format(traceId, TraceContext.newSpanId()));
        return execution.execute(request, body);
    }
}
