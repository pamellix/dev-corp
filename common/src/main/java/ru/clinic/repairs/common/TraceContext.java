package ru.clinic.repairs.common;

import java.security.SecureRandom;

/**
 * Заголовок traceparent: общий номер пути и номер куска работы.
 * Нулевой номер не принимаем: по стандарту это «номера нет».
 */
public final class TraceContext {

    public static final String HEADER = "traceparent";

    private static final SecureRandom RANDOM = new SecureRandom();

    private TraceContext() {
    }

    public record Parsed(String traceId, String spanId) {
    }

    public static Parsed parse(String header) {
        if (header == null) {
            return null;
        }
        String[] parts = header.trim().split("-");
        if (parts.length != 4 || !"00".equals(parts[0])) {
            return null;
        }
        if (!isHex(parts[1], 32) || !isHex(parts[2], 16) || isAllZero(parts[1]) || isAllZero(parts[2])) {
            return null;
        }
        return new Parsed(parts[1], parts[2]);
    }

    public static String format(String traceId, String spanId) {
        return "00-" + traceId + "-" + spanId + "-01";
    }

    public static String newTraceId() {
        return hex(16);
    }

    public static String newSpanId() {
        return hex(8);
    }

    private static String hex(int bytes) {
        byte[] buffer = new byte[bytes];
        RANDOM.nextBytes(buffer);
        StringBuilder out = new StringBuilder(bytes * 2);
        for (byte value : buffer) {
            out.append(String.format("%02x", value));
        }
        if (isAllZero(out.toString())) {
            return hex(bytes);
        }
        return out.toString();
    }

    private static boolean isHex(String value, int length) {
        if (value == null || value.length() != length) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            boolean digit = ch >= '0' && ch <= '9';
            boolean lower = ch >= 'a' && ch <= 'f';
            if (!digit && !lower) {
                return false;
            }
        }
        return true;
    }

    private static boolean isAllZero(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) != '0') {
                return false;
            }
        }
        return true;
    }
}
