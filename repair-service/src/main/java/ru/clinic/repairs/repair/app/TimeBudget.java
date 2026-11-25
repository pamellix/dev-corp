package ru.clinic.repairs.repair.app;

import java.time.Duration;

public final class TimeBudget {

    private final long deadlineNanos;

    public TimeBudget(Duration budget) {
        this.deadlineNanos = System.nanoTime() + budget.toNanos();
    }

    public Duration remaining() {
        long left = deadlineNanos - System.nanoTime();
        return left <= 0 ? Duration.ZERO : Duration.ofNanos(left);
    }
}
