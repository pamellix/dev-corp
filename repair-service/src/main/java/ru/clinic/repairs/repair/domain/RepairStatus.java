package ru.clinic.repairs.repair.domain;

public enum RepairStatus {
    SUBMITTED("Ждёт решения руководителя"),
    APPROVED("Согласована, ждёт мастера"),
    REJECTED("Отклонена"),
    IN_PROGRESS("Мастер чинит"),
    DONE("Готово"),
    CANCELLED("Отменена");

    private final String title;

    RepairStatus(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }
}
