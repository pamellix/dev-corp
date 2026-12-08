package ru.clinic.repairs.repair.app;

import java.time.Duration;
import java.util.Optional;

public class NotifyCallException extends RuntimeException {

    private final boolean temporary;
    private final Optional<Duration> retryAfter;

    public NotifyCallException(String message, boolean temporary) {
        this(message, temporary, Optional.empty());
    }

    public NotifyCallException(String message, boolean temporary, Optional<Duration> retryAfter) {
        super(message);
        this.temporary = temporary;
        this.retryAfter = retryAfter == null ? Optional.empty() : retryAfter;
    }

    public boolean temporary() {
        return temporary;
    }

    public Optional<Duration> retryAfter() {
        return retryAfter;
    }
}
