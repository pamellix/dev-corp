package ru.clinic.repairs.repair.app;

public record NotifyOutcome(boolean delivered, String detail) {

    public static NotifyOutcome ok() {
        return new NotifyOutcome(true, "отправлено");
    }

    public static NotifyOutcome pending(String detail) {
        return new NotifyOutcome(false, detail);
    }
}
