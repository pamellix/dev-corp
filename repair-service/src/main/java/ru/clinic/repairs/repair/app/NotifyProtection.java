package ru.clinic.repairs.repair.app;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import ru.clinic.repairs.repair.config.ResilienceProperties;

import java.time.Duration;
import java.util.function.Supplier;

@Component
public final class NotifyProtection {

    private static final Logger log = LoggerFactory.getLogger(NotifyProtection.class);

    private final RateLimiter rateLimiter;
    private final Bulkhead bulkhead;
    private final CircuitBreaker circuitBreaker;
    private final RepairMetrics metrics;

    public NotifyProtection(ResilienceProperties settings, RepairMetrics metrics) {
        this.metrics = metrics;
        rateLimiter = RateLimiter.of("notify", RateLimiterConfig.custom()
                .limitForPeriod(settings.limitForPeriod())
                .limitRefreshPeriod(settings.limitRefreshPeriod())
                .timeoutDuration(Duration.ZERO)
                .build());
        bulkhead = Bulkhead.of("notify", BulkheadConfig.custom()
                .maxConcurrentCalls(settings.maxConcurrentCalls())
                .build());
        circuitBreaker = CircuitBreaker.of("notify", CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(settings.windowSize())
                .minimumNumberOfCalls(settings.minimumCalls())
                .failureRateThreshold(settings.failureThresholdPercent())
                .waitDurationInOpenState(settings.openWait())
                .permittedNumberOfCallsInHalfOpenState(settings.halfOpenCalls())
                .recordException(NotifyProtection::recordsFailure)
                .ignoreException(NotifyProtection::ignoresFailure)
                .build());
        circuitBreaker.getEventPublisher().onStateTransition(event -> {
            log.warn("notify.breaker.transition from={} to={}",
                    event.getStateTransition().getFromState(),
                    event.getStateTransition().getToState());
            metrics.notifyBreakerTransition();
            metrics.notifyBreakerState(event.getStateTransition().getToState().name().toLowerCase());
        });
        metrics.notifyBreakerState(circuitBreaker.getState().name().toLowerCase());
        bulkhead.getEventPublisher().onCallRejected(event ->
                metrics.notifyBulkheadAvailable(bulkhead.getMetrics().getAvailableConcurrentCalls()));
        bulkhead.getEventPublisher().onCallPermitted(event ->
                metrics.notifyBulkheadAvailable(bulkhead.getMetrics().getAvailableConcurrentCalls()));
    }

    public <T> T execute(Supplier<T> call) {
        try {
            return rateLimiter.executeSupplier(() -> bulkhead.executeSupplier(() ->
                    circuitBreaker.executeSupplier(call)));
        } catch (RequestNotPermitted ex) {
            metrics.notifyOperation("RATE_LIMIT");
            throw new NotifyRejectedException(NotifyRejectReason.RATE_LIMIT, ex);
        } catch (BulkheadFullException ex) {
            metrics.notifyOperation("CAPACITY_LIMIT");
            throw new NotifyRejectedException(NotifyRejectReason.CAPACITY_LIMIT, ex);
        } catch (CallNotPermittedException ex) {
            metrics.notifyOperation("CIRCUIT_OPEN");
            throw new NotifyRejectedException(NotifyRejectReason.CIRCUIT_OPEN, ex);
        } finally {
            metrics.notifyBulkheadAvailable(bulkhead.getMetrics().getAvailableConcurrentCalls());
        }
    }

    CircuitBreaker circuitBreaker() {
        return circuitBreaker;
    }

    Bulkhead bulkhead() {
        return bulkhead;
    }

    private static boolean recordsFailure(Throwable ex) {
        return ex instanceof NotifyCallException failure && failure.temporary();
    }

    private static boolean ignoresFailure(Throwable ex) {
        return ex instanceof NotifyCallException failure && !failure.temporary();
    }
}