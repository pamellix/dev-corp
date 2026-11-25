package ru.clinic.repairs.repair.app;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public final class Fingerprint {

    private Fingerprint() {
    }

    public static String of(String clinic, String equipment, String description, String location) {
        String raw = clean(clinic) + "\n" + clean(equipment) + "\n" + clean(description) + "\n" + clean(location);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte value : digest) {
                hex.append(String.format("%02x", value));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
