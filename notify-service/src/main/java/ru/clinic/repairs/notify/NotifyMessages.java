package ru.clinic.repairs.notify;

import java.util.UUID;

public final class NotifyMessages {

    private NotifyMessages() {
    }

    public record NotifyRequest(UUID repairId, String equipment, String text) {
    }

    public record NotifyResponse(String status, boolean replayed) {
    }
}
