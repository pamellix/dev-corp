package ru.clinic.repairs.common;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.api.trace.TracerProvider;
import io.opentelemetry.context.Context;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;

/**
 * Отправка трасс в Tempo в фоне. Пустой адрес оставляет пустой трассировщик:
 * запрос не ждёт сборщик и не падает, если Tempo не запущен.
 */
public final class TraceExport {

    private static final Logger log = LoggerFactory.getLogger(TraceExport.class);
    private static final Tracer NOOP = TracerProvider.noop().get("clinic");

    private static volatile Tracer tracer = NOOP;
    private static volatile boolean installed;

    private TraceExport() {
    }

    public static synchronized void install(String serviceName, String endpoint) {
        if (installed || endpoint == null || endpoint.isBlank()) {
            return;
        }
        try {
            OtlpHttpSpanExporter exporter = OtlpHttpSpanExporter.builder()
                    .setEndpoint(endpoint)
                    .setTimeout(Duration.ofSeconds(2))
                    .build();
            SdkTracerProvider provider = SdkTracerProvider.builder()
                    .setResource(Resource.create(Attributes.of(
                            AttributeKey.stringKey("service.name"), serviceName)))
                    .addSpanProcessor(BatchSpanProcessor.builder(exporter).build())
                    .build();
            OpenTelemetrySdk.builder().setTracerProvider(provider).buildAndRegisterGlobal();
            tracer = provider.get("clinic");
            installed = true;
            Runtime.getRuntime().addShutdownHook(new Thread(provider::close));
            log.info("трассы уходят в {}", endpoint);
        } catch (RuntimeException ex) {
            log.warn("трассы не отправляются: {}", ex.toString());
        }
    }

    public static Span startServer(String name, TraceContext.Parsed incoming) {
        var builder = tracer.spanBuilder(name).setSpanKind(SpanKind.SERVER);
        if (incoming != null) {
            SpanContext parent = SpanContext.createFromRemoteParent(
                    incoming.traceId(),
                    incoming.spanId(),
                    TraceFlags.getSampled(),
                    TraceState.getDefault());
            builder.setParent(Context.root().with(Span.wrap(parent)));
        }
        return builder.startSpan();
    }

    public static Span startClient(String name) {
        return tracer.spanBuilder(name).setSpanKind(SpanKind.CLIENT).startSpan();
    }

    static void use(Tracer replacement) {
        tracer = replacement == null ? NOOP : replacement;
    }

    static void reset() {
        tracer = NOOP;
    }
}
