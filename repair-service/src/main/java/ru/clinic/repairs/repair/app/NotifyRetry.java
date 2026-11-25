package ru.clinic.repairs.repair.app;

import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Две попытки и только если сбой временный и бюджет времени ещё не кончился.
 * Ответ 500 и обычные ошибки клиента не повторяем.
 */
public final class NotifyRetry {

    private static final Logger log = LoggerFactory.getLogger(NotifyRetry.class);

    private final Duration wait;
    private final Duration budget;

    public NotifyRetry(Duration wait, Duration budget) {
        this.wait = wait;
        this.budget = budget;
    }

    public NotifyOutcome run(Supplier<NotifyOutcome> call) {
        TimeBudget timeBudget = new TimeBudget(budget);
        AtomicInteger attempt = new AtomicInteger();
        Retry retry = Retry.of("notify", RetryConfig.custom()
                .maxAttempts(2)
                .intervalFunction(number -> wait.toMillis())
                .retryOnException(ex -> ex instanceof NotifyCallException failure
                        && failure.temporary()
                        && timeBudget.remaining().compareTo(wait) > 0)
                .failAfterMaxAttempts(true)
                .build());
        retry.getEventPublisher().onRetry(event -> log.warn(
                "уведомление, попытка {} не удалась: {}",
                event.getNumberOfRetryAttempts(),
                event.getLastThrowable() == null ? "нет ответа сервиса уведомлений" : event.getLastThrowable().getMessage()));
        Supplier<NotifyOutcome> decorated = Retry.decorateSupplier(retry, () -> {
            int number = attempt.incrementAndGet();
            log.info("уведомление, попытка {}", number);
            return call.get();
        });
        return decorated.get();
    }
}
