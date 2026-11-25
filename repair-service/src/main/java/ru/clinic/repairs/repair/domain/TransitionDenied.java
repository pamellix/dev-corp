package ru.clinic.repairs.repair.domain;

public final class TransitionDenied extends RuntimeException {

    private final String code;

    public TransitionDenied(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
