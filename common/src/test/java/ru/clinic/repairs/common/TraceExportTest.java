package ru.clinic.repairs.common;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Scope;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TraceExportTest {

    @AfterEach
    void reset() {
        TraceExport.reset();
    }

    @Test
    void clientSpanKeepsTheIncomingTrace() {
        InMemorySpanExporter exporter = InMemorySpanExporter.create();
        SdkTracerProvider provider = SdkTracerProvider.builder()
                .addSpanProcessor(SimpleSpanProcessor.create(exporter))
                .build();
        TraceExport.use(provider.get("clinic"));
        String traceId = TraceContext.newTraceId();
        String parentSpanId = TraceContext.newSpanId();

        Span server = TraceExport.startServer(
                "GET /api/repairs", new TraceContext.Parsed(traceId, parentSpanId));
        try (Scope ignored = server.makeCurrent()) {
            Span client = TraceExport.startClient("POST /api/notifications");
            client.end();
        } finally {
            server.end();
        }

        List<SpanData> spans = exporter.getFinishedSpanItems();
        SpanData serverSpan = spans.stream()
                .filter(span -> span.getName().startsWith("GET"))
                .findFirst()
                .orElseThrow();
        SpanData clientSpan = spans.stream()
                .filter(span -> span.getName().startsWith("POST"))
                .findFirst()
                .orElseThrow();
        assertEquals(traceId, serverSpan.getTraceId());
        assertEquals(traceId, clientSpan.getTraceId());
        assertEquals(parentSpanId, serverSpan.getParentSpanId());
        assertEquals(serverSpan.getSpanId(), clientSpan.getParentSpanId());
        provider.close();
    }
}
