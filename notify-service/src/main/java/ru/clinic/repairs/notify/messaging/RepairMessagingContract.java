package ru.clinic.repairs.notify.messaging;

public final class RepairMessagingContract {

    public static final String EXCHANGE = "repairs.domain.v1";
    public static final String AUDIT_QUEUE = "repairs.notify.audit.v1";
    public static final String DEAD_LETTER_EXCHANGE = "repairs.dead-letter.v1";
    public static final String AUDIT_DLQ = "repairs.notify.audit.dlq.v1";
    public static final String CREATED = "repair.created.v1";
    public static final String STATUS_CHANGED = "repair.status_changed.v1";

    private RepairMessagingContract() {
    }
}