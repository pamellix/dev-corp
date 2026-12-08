package ru.clinic.repairs.common;

import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Номер запроса — один UUID на весь путь через три программы.
 * Кривой, пустой или повторенный заголовок заменяем своим.
 */
public final class RequestIds {

    public static final String HEADER = "X-Request-ID";

    private static final Pattern UUID_FORMAT = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private RequestIds() {
    }

    public static String normalize(List<String> rawValues) {
        if (rawValues != null && rawValues.size() == 1) {
            String candidate = rawValues.get(0);
            if (candidate != null
                    && candidate.length() == 36
                    && UUID_FORMAT.matcher(candidate).matches()) {
                return UUID.fromString(candidate).toString();
            }
        }
        return UUID.randomUUID().toString();
    }
}