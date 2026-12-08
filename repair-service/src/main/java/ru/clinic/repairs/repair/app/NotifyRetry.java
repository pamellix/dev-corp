package ru.clinic.repairs.repair.app;

import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Две попытки и только если сбой временный и бюджет времени ещё не кончился.
 * Ответ 500 и обычные ошибки клиента не повторяем.
 */
public final class NotifyRetry {

    private static final Logger log = LoggerFactory.getLogger(NotifyRetry.class);
    private static final int MAX_ATTEMPTS = 2;

    private final Duration initialWait;
    private final Duration maxWait;
    private final double jitter;
    private final Duration budget;
    private final Duration reserve;
    private final Duration attemptAllowance;
    private final NotifyRetryMetrics metrics;

    public NotifyRetry(
            Duration initialWait,
            Duration maxWait,
            double jitter,
            Duration budget,
            Duration reserve,
            Duration attemptAllowance) {
        this(initialWait, maxWait, jitter, budget, reserve, attemptAllowance, NotifyRetryMetrics.noop());
    }

    NotifyRetry(
            Duration initialWait,
            Duration maxWait,
            double jitter,
            Duration budget,
            Duration reserve,
            Duration attemptAllowance,
            NotifyRetryMetrics metrics) {
        this.initialWait = initialWait;
        this.maxWait = maxWait;
        this.jitter = jitter;
        this.budget = budget;
        this.reserve = reserve;
        this.attemptAllowance = attemptAllowance;
        this.metrics = metrics;
    }

    public NotifyOutcome run(Supplier<NotifyOutcome> call) {
        TimeBudget timeBudget = new TimeBudget(budget);
        AtomicInteger attempt = new AtomicInteger();
        AtomicReference<Optional<Duration>> lastRetryAfter = new AtomicReference<>(Optional.empty());
        AtomicBoolean operationRecorded = new AtomicBoolean();
        Retry retry = Retry.of("notify", RetryConfig.custom()
                .maxAttempts(MAX_ATTEMPTS)
                .intervalFunction(attemptNumber ->
                        waitBeforeRetry(attemptNumber.longValue(), lastRetryAfter.get()))
                .retryOnException(ex -> {
                    if (ex instanceof NotifyCallException failure) {
                        lastRetryAfter.set(failure.retryAfter());
                    }
                    return shouldRetry(ex, timeBudget, lastRetryAfter.get());
                })
                .failAfterMaxAttempts(true)
                .build());
        retry.getEventPublisher().onRetry(event -> {
            metrics.retry();
            log.warn(
                    "notify.retry attempt={} reason={}",
                    event.getNumberOfRetryAttempts(),
                    event.getLastThrowable() == null ? "нет ответа" : event.getLastThrowable().getMessage());
        });
        Supplier<NotifyOutcome> decorated = Retry.decorateSupplier(retry, () -> {
            int number = attempt.incrementAndGet();
            log.info("notify.attempt number={}", number);
            try {
                NotifyOutcome outcome = call.get();
                metrics.attempt("success");
                metrics.operation("success");
                operationRecorded.set(true);
                return outcome;
            } catch (NotifyCallException ex) {
                metrics.attempt("failure");
                lastRetryAfter.set(ex.retryAfter());
                throw ex;
            }
        });
        try {
            return decorated.get();
        } catch (NotifyCallException ex) {
            if (!operationRecorded.get()) {
                String result = exhaustedBudget(ex, timeBudget, lastRetryAfter.get())
                        ? "budget_exhausted"
                        : "failure";
                metrics.operation(result);
                operationRecorded.set(true);
            }
            throw ex;
        }
    }

    private boolean shouldRetry(Throwable ex, TimeBudget timeBudget, Optional<Duration> retryAfter) {
        if (!(ex instanceof NotifyCallException failure) || !failure.temporary()) {
            return false;
        }
        if (exhaustedBudget(failure, timeBudget, retryAfter)) {
            return false;
        }
        Duration wait = Duration.ofMillis(waitBeforeRetry(1L, retryAfter));
        return timeBudget.remaining().compareTo(wait.plus(attemptAllowance).plus(reserve)) >= 0;
    }

    private boolean exhaustedBudget(Throwable ex, TimeBudget timeBudget, Optional<Duration> retryAfter) {
        if (!(ex instanceof NotifyCallException failure) || !failure.temporary()) {
            return false;
        }
        Duration wait = Duration.ofMillis(waitBeforeRetry(1L, retryAfter));
        return timeBudget.remaining().compareTo(wait.plus(attemptAllowance).plus(reserve)) < 0;
    }

    private long waitBeforeRetry(Long attemptNumber, Optional<Duration> retryAfter) {
        long base = Math.min(maxWait.toMillis(), initialWait.toMillis() * (1L << Math.max(0, attemptNumber - 1)));
        double spread = 1.0 + jitter * (ThreadLocalRandom.current().nextDouble() * 2.0 - 1.0);
        long policyWait = Math.min(maxWait.toMillis(), Math.round(base * spread));
        long serverWait = retryAfter.map(Duration::toMillis).orElse(0L);
        return Math.max(policyWait, serverWait);
    }

    public interface NotifyRetryMetrics {
        void attempt(String result);

        void retry();

        void operation(String result);

        static NotifyRetryMetrics noop() {
            return new NotifyRetryMetrics() {
                @Override
                public void attempt(String result) {
                }

                @Override
                public void retry() {
                }

                @Override
                public void operation(String result) {
                }
            };
        }
    }
}