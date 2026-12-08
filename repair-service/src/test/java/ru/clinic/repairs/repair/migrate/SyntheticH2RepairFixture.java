package ru.clinic.repairs.repair.migrate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Objects;

/**
 * Ephemeral H2 file pre-V3 schema with generic test rows (not user data).
 */
final class SyntheticH2RepairFixture {

    static final String REQUEST_A = "00000000-0000-4000-8000-000000000001";
    static final String REQUEST_B = "00000000-0000-4000-8000-000000000002";

    record Snapshot(Path h2FilePrefix, long maxRepairNumber, long repairs, long histories) {
    }

    private SyntheticH2RepairFixture() {
    }

    static Snapshot create() throws SQLException, IOException {
        Path dir = Files.createTempDirectory("clinic-synthetic-h2-");
        Path prefix = dir.resolve("repair");
        String url = "jdbc:h2:file:" + prefix + ";MODE=PostgreSQL";
        try (Connection h2 = DriverManager.getConnection(url, "sa", "")) {
            applyMigration(h2, "db/migration/V1__create_repair.sql");
            applyMigration(h2, "db/migration/V2__add_location.sql");
            Instant at = Instant.parse("2026-01-01T00:00:00Z");
            String ts = at.toString().replace('T', ' ').replace("Z", "+00:00");
            try (Statement st = h2.createStatement()) {
                st.execute("""
                        INSERT INTO repair_request (
                            id, request_number, clinic, equipment, description, location, status, created_by,
                            version, created_at, updated_at
                        ) VALUES
                        ('%s', 'REP-1104', 'Synth Clinic', 'Device A', 'Broken A', 'A1', 'SUBMITTED', 'tester', 0, '%s', '%s'),
                        ('%s', 'REP-1105', 'Synth Clinic', 'Device B', 'Broken B', 'B2', 'SUBMITTED', 'tester', 1, '%s', '%s')
                        """.formatted(REQUEST_A, ts, ts, REQUEST_B, ts, ts));
                st.execute("""
                        INSERT INTO repair_history (request_id, from_status, to_status, actor, created_at) VALUES
                        ('%s', NULL, 'SUBMITTED', 'tester', '%s'),
                        ('%s', NULL, 'SUBMITTED', 'tester', '%s')
                        """.formatted(REQUEST_A, ts, REQUEST_B, ts));
                st.execute("""
                        INSERT INTO repair_idempotency (actor, idempotency_key, fingerprint, request_id) VALUES
                        ('tester', 'aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee', 'fp1', '%s')
                        """.formatted(REQUEST_A));
                st.execute("""
                        INSERT INTO open_equipment (clinic, equipment, request_id) VALUES
                        ('Synth Clinic', 'Device A', '%s')
                        """.formatted(REQUEST_A));
            }
        }
        return new Snapshot(prefix, 1105L, 2L, 2L);
    }

    private static void applyMigration(Connection h2, String resource) throws IOException, SQLException {
        String sql;
        try (var in = Objects.requireNonNull(
                SyntheticH2RepairFixture.class.getClassLoader().getResourceAsStream(resource),
                resource)) {
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (Statement st = h2.createStatement()) {
            for (String part : sql.split(";")) {
                String statement = part.trim();
                if (!statement.isEmpty()) {
                    st.execute(statement);
                }
            }
        }
    }
}