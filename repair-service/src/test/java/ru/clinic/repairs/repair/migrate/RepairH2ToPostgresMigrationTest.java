package ru.clinic.repairs.repair.migrate;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RepairH2ToPostgresMigrationTest {

    @Test
    void parsesRequestNumberSuffix() {
        assertEquals(1105L, RepairH2ToPostgresMigration.parseSequenceNumber("REP-1105"));
        assertEquals(1100L, RepairH2ToPostgresMigration.parseSequenceNumber(""));
    }

    @Test
    void refusesUnconfirmedApplicationDatabase() {
        MigrationException ex = assertThrows(MigrationException.class, () ->
                MigrationTargetPolicy.requireSafeTarget("jdbc:postgresql://127.0.0.1:5432/clinic", null));
        assertEquals(
                "unsafe target database \"clinic\"; use *_migrate/*_import/*_test for rehearsal"
                        + " or pass --confirm-target=clinic after verifying the DB is empty",
                ex.getMessage());
    }

    @Test
    void allowsExplicitConfirmationForApplicationDatabase() {
        MigrationTargetPolicy.requireSafeTarget("jdbc:postgresql://127.0.0.1:5432/clinic", "clinic");
    }

    @Test
    void allowsThrowawayDatabaseName() {
        MigrationTargetPolicy.requireSafeTarget("jdbc:postgresql://127.0.0.1:5432/clinic_h2_migrate", null);
    }
}