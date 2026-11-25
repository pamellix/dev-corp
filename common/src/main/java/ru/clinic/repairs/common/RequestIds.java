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

    private static final Pattern CANONICAL = Pattern.compile(
            "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");

    private RequestIds() {
    }

    public static String normalize(List<String> rawValues) {
        if (rawValues != null && rawValues.size() == 1 && rawValues.get(0) != null
                && CANONICAL.matcher(rawValues.get(0)).matches()) {
            return rawValues.get(0);
        }
        return UUID.randomUUID().toString();
    }
}
