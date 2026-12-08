package ru.clinic.repairs.gateway.config;

import java.io.IOException;

public class BearerTokenUnavailableException extends IOException {

    public BearerTokenUnavailableException() {
        super("Нет access token для вызова сервиса заявок");
    }
}