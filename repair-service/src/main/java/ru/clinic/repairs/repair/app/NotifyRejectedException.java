package ru.clinic.repairs.repair.app;

public final class NotifyRejectedException extends RuntimeException {

    private final NotifyRejectReason reason;

    public NotifyRejectedException(NotifyRejectReason reason, Throwable cause) {
        super(reason.name(), cause);
        this.reason = reason;
    }

    public NotifyRejectReason reason() {
        return reason;
    }
}