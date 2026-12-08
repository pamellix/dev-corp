package ru.clinic.repairs.common;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequestIdsTest {

    @Test
    void keepsOneCanonicalId() {
        String id = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";
        assertEquals(id, RequestIds.normalize(List.of(id)));
    }

    @Test
    void normalizesUppercaseUuidToLowercase() {
        assertEquals(
                "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
                RequestIds.normalize(List.of("AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE")));
    }

    @Test
    void replacesMissingInvalidAndDuplicates() {
        assertUuid(RequestIds.normalize(List.of()));
        assertUuid(RequestIds.normalize(null));
        assertUuid(RequestIds.normalize(List.of("not-a-uuid")));
        String replaced = RequestIds.normalize(List.of(
                "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
                "bbbbbbbb-bbbb-4ccc-8ddd-eeeeeeeeeeee"));
        assertUuid(replaced);
        assertNotEquals("aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee", replaced);
    }

    private static void assertUuid(String value) {
        assertTrue(value.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"));
    }
}