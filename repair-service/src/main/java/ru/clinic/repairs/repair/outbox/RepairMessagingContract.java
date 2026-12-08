package ru.clinic.repairs.repair.outbox;

public final class RepairMessagingContract {

    public static final String EXCHANGE = "repairs.domain.v1";
    public static final String CREATED = "repair.created.v1";
    public static final String STATUS_CHANGED = "repair.status_changed.v1";

    private RepairMessagingContract() {
    }
}