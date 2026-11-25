package ru.clinic.repairs.repair.app;

public class NotifyCallException extends RuntimeException {

    private final boolean temporary;

    public NotifyCallException(String message, boolean temporary) {
        super(message);
        this.temporary = temporary;
    }

    public boolean temporary() {
        return temporary;
    }
}
