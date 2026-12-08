package ru.clinic.repairs.repair.migrate;

import org.flywaydb.core.Flyway;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Copies repair tables from a read-only H2 file into PostgreSQL after Flyway V1–V3.
 */
public final class RepairH2ToPostgresMigration {

    private final Path h2File;
    private final String pgUrl;
    private final String pgUser;
    private final String pgPassword;
    private final String confirmTarget;

    RepairH2ToPostgresMigration(Path h2File, String pgUrl, String pgUser, String pgPassword, String confirmTarget) {
        this.h2File = h2File;
        this.pgUrl = pgUrl;
        this.pgUser = pgUser;
        this.pgPassword = pgPassword;
        this.confirmTarget = confirmTarget;
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = parseArgs(args);
        Path h2 = Path.of(require(opts, "h2-file")).toAbsolutePath().normalize();
        String jdbcUrl = require(opts, "jdbc-url");
        String user = require(opts, "jdbc-user");
        String password = opts.getOrDefault("jdbc-password", "");
        String confirm = opts.get("confirm-target");
        new RepairH2ToPostgresMigration(h2, jdbcUrl, user, password, confirm).run();
        System.out.println("MIGRATE_OK");
    }

    void run() throws Exception {
        Path mvDb = h2File.resolveSibling(h2File.getFileName() + ".mv.db");
        if (!Files.exists(mvDb) && !Files.isRegularFile(Path.of(h2File + ".mv.db"))) {
            throw new MigrationException("H2 database file not found for prefix: " + h2File);
        }
        MigrationTargetPolicy.requireSafeTarget(pgUrl, confirmTarget);

        String h2Url = "jdbc:h2:file:" + h2File + ";ACCESS_MODE_DATA=r;MODE=PostgreSQL";
        Map<String, Long> sourceCounts = readCounts(h2Url, "sa", "");

        try (Connection pg = pgConnection()) {
            requireEmptyTarget(pg);
        }

        Flyway.configure()
                .dataSource(pgUrl, pgUser, pgPassword)
                .locations("classpath:db/migration")
                .load()
                .migrate();

        try (Connection h2 = DriverManager.getConnection(h2Url, "sa", "");
             Connection pg = pgConnection()) {
            pg.setAutoCommit(false);
            try {
                copyRepairRequests(h2, pg);
                copyRepairHistory(h2, pg);
                copyIdempotency(h2, pg);
                copyOpenEquipment(h2, pg);
                alignSequence(h2, pg);
                resetIdentitySequences(pg);
                pg.commit();
            } catch (RuntimeException ex) {
                pg.rollback();
                throw ex;
            }
        }

        try (Connection pg = pgConnection()) {
            verify(sourceCounts, pg);
        }
        System.out.println("VERIFY_COUNTS repairs=" + sourceCounts.get("repair_request")
                + " histories=" + sourceCounts.get("repair_history")
                + " idempotency=" + sourceCounts.get("repair_idempotency")
                + " open_equipment=" + sourceCounts.get("open_equipment"));
    }

    private static Map<String, Long> readCounts(String h2Url, String user, String password) throws SQLException {
        Map<String, Long> counts = new LinkedHashMap<>();
        try (Connection h2 = DriverManager.getConnection(h2Url, user, password)) {
            counts.put("repair_request", scalar(h2, "SELECT COUNT(*) FROM repair_request"));
            counts.put("repair_history", scalar(h2, "SELECT COUNT(*) FROM repair_history"));
            counts.put("repair_idempotency", scalar(h2, "SELECT COUNT(*) FROM repair_idempotency"));
            counts.put("open_equipment", scalar(h2, "SELECT COUNT(*) FROM open_equipment"));
        }
        if (counts.get("repair_request") == 0) {
            throw new MigrationException("source H2 has zero repair_request rows; nothing to migrate");
        }
        return counts;
    }

    private Connection pgConnection() throws SQLException {
        return DriverManager.getConnection(pgUrl, pgUser, pgPassword);
    }

    private static void requireEmptyTarget(Connection pg) throws SQLException {
        long existing = scalar(pg, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_name = 'repair_request'");
        if (existing == 0) {
            return;
        }
        long rows = scalar(pg, "SELECT COUNT(*) FROM repair_request");
        if (rows > 0) {
            throw new MigrationException("target already contains repair_request rows (" + rows + "); refusing to overwrite");
        }
    }

    private static void copyRepairRequests(Connection h2, Connection pg) throws SQLException {
        String select = """
                SELECT id, request_number, clinic, equipment, description, location, status, created_by,
                       decision_comment, notification_state, version, created_at, updated_at
                FROM repair_request""";
        String insert = """
                INSERT INTO repair_request (
                    id, request_number, clinic, equipment, description, location, status, created_by,
                    decision_comment, notification_state, version, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""";
        try (Statement st = h2.createStatement(); ResultSet rs = st.executeQuery(select);
             PreparedStatement ps = pg.prepareStatement(insert)) {
            while (rs.next()) {
                ps.setObject(1, UUID.fromString(rs.getString("id")));
                ps.setString(2, rs.getString("request_number"));
                ps.setString(3, rs.getString("clinic"));
                ps.setString(4, rs.getString("equipment"));
                ps.setString(5, rs.getString("description"));
                ps.setString(6, rs.getString("location"));
                ps.setString(7, rs.getString("status"));
                ps.setString(8, rs.getString("created_by"));
                ps.setString(9, rs.getString("decision_comment"));
                ps.setString(10, rs.getString("notification_state"));
                long version = rs.getObject("version") == null ? 0L : rs.getLong("version");
                ps.setLong(11, version);
                ps.setTimestamp(12, rs.getTimestamp("created_at"));
                ps.setTimestamp(13, rs.getTimestamp("updated_at"));
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private static void copyRepairHistory(Connection h2, Connection pg) throws SQLException {
        String insert = """
                INSERT INTO repair_history (id, request_id, from_status, to_status, actor, comment, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)""";
        try (Statement st = h2.createStatement();
             ResultSet rs = st.executeQuery("SELECT id, request_id, from_status, to_status, actor, comment, created_at FROM repair_history");
             PreparedStatement ps = pg.prepareStatement(insert)) {
            while (rs.next()) {
                ps.setLong(1, rs.getLong("id"));
                ps.setObject(2, UUID.fromString(rs.getString("request_id")));
                ps.setString(3, rs.getString("from_status"));
                ps.setString(4, rs.getString("to_status"));
                ps.setString(5, rs.getString("actor"));
                ps.setString(6, rs.getString("comment"));
                ps.setTimestamp(7, rs.getTimestamp("created_at"));
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private static void copyIdempotency(Connection h2, Connection pg) throws SQLException {
        String insert = """
                INSERT INTO repair_idempotency (id, actor, idempotency_key, fingerprint, request_id)
                VALUES (?, ?, ?, ?, ?)""";
        try (Statement st = h2.createStatement();
             ResultSet rs = st.executeQuery("SELECT id, actor, idempotency_key, fingerprint, request_id FROM repair_idempotency");
             PreparedStatement ps = pg.prepareStatement(insert)) {
            while (rs.next()) {
                ps.setLong(1, rs.getLong("id"));
                ps.setString(2, rs.getString("actor"));
                ps.setString(3, rs.getString("idempotency_key"));
                ps.setString(4, rs.getString("fingerprint"));
                ps.setObject(5, UUID.fromString(rs.getString("request_id")));
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private static void copyOpenEquipment(Connection h2, Connection pg) throws SQLException {
        String insert = "INSERT INTO open_equipment (id, clinic, equipment, request_id) VALUES (?, ?, ?, ?)";
        try (Statement st = h2.createStatement();
             ResultSet rs = st.executeQuery("SELECT id, clinic, equipment, request_id FROM open_equipment");
             PreparedStatement ps = pg.prepareStatement(insert)) {
            while (rs.next()) {
                ps.setLong(1, rs.getLong("id"));
                ps.setString(2, rs.getString("clinic"));
                ps.setString(3, rs.getString("equipment"));
                ps.setObject(4, UUID.fromString(rs.getString("request_id")));
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private static void resetIdentitySequences(Connection pg) throws SQLException {
        for (String table : new String[] {"repair_history", "repair_idempotency", "open_equipment"}) {
            try (Statement st = pg.createStatement()) {
                st.execute("SELECT setval(pg_get_serial_sequence('" + table + "', 'id'), "
                        + "COALESCE((SELECT MAX(id) FROM " + table + "), 1), true)");
            }
        }
    }

    private static void alignSequence(Connection h2, Connection pg) throws SQLException {
        long next;
        try (Statement st = h2.createStatement();
             ResultSet rs = st.executeQuery("SELECT MAX(request_number) FROM repair_request")) {
            rs.next();
            next = parseSequenceNumber(rs.getString(1));
        }
        try (Statement st = pg.createStatement()) {
            st.execute("SELECT setval('repair_number_seq', " + next + ", true)");
        }
    }

    static long parseSequenceNumber(String requestNumber) {
        if (requestNumber == null || requestNumber.isBlank()) {
            return 1100L;
        }
        String digits = requestNumber.replaceAll("\\D+", "");
        return digits.isEmpty() ? 1100L : Long.parseLong(digits);
    }

    private static void verify(Map<String, Long> sourceCounts, Connection pg) throws SQLException {
        for (var entry : sourceCounts.entrySet()) {
            long target = scalar(pg, "SELECT COUNT(*) FROM " + entry.getKey());
            if (target != entry.getValue()) {
                throw new MigrationException("count mismatch for " + entry.getKey() + ": expected "
                        + entry.getValue() + ", got " + target);
            }
        }
        long orphanHistory = scalar(pg, """
                SELECT COUNT(*) FROM repair_history h
                LEFT JOIN repair_request r ON r.id = h.request_id
                WHERE r.id IS NULL""");
        if (orphanHistory > 0) {
            throw new MigrationException("orphan repair_history rows: " + orphanHistory);
        }
        long badUuid = scalar(pg, """
                SELECT COUNT(*) FROM repair_request
                WHERE id IS NULL OR length(id::text) <> 36""");
        if (badUuid > 0) {
            throw new MigrationException("invalid UUID ids in repair_request: " + badUuid);
        }
        long nullVersion = scalar(pg, "SELECT COUNT(*) FROM repair_request WHERE version IS NULL");
        if (nullVersion > 0) {
            throw new MigrationException("repair_request.version must be NOT NULL after migrate");
        }
        try (Statement st = pg.createStatement(); ResultSet rs = st.executeQuery(
                "SELECT conname FROM pg_constraint WHERE conname = 'fk_history_request'")) {
            if (!rs.next()) {
                throw new MigrationException("missing fk_history_request constraint");
            }
        }
        verifyRepairNumberSequence(pg);
    }

    private static void verifyRepairNumberSequence(Connection pg) throws SQLException {
        long maxImported = maxImportedRepairNumber(pg);
        long lastValue;
        boolean isCalled;
        try (Statement st = pg.createStatement();
             ResultSet rs = st.executeQuery("SELECT last_value, is_called FROM repair_number_seq")) {
            rs.next();
            lastValue = rs.getLong(1);
            isCalled = rs.getBoolean(2);
        }
        long nextNumber = isCalled ? lastValue + 1 : lastValue;
        if (nextNumber <= maxImported) {
            throw new MigrationException(
                    "repair_number_seq would collide with imported numbers (max imported="
                            + maxImported + ", next would be " + nextNumber + ")");
        }
    }

    static long maxImportedRepairNumber(Connection pg) throws SQLException {
        return scalar(pg, """
                SELECT COALESCE(MAX(NULLIF(regexp_replace(request_number, '[^0-9]', '', 'g'), '')::bigint), 0)
                FROM repair_request""");
    }

    private static long scalar(Connection connection, String sql) throws SQLException {
        try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> map = new LinkedHashMap<>();
        for (String arg : args) {
            if (!arg.startsWith("--") || !arg.contains("=")) {
                throw new MigrationException("argument must be --key=value: " + arg);
            }
            int eq = arg.indexOf('=');
            map.put(arg.substring(2, eq), arg.substring(eq + 1));
        }
        return map;
    }

    private static String require(Map<String, String> map, String key) {
        String value = map.get(key);
        if (value == null || value.isBlank()) {
            throw new MigrationException("missing --" + key);
        }
        return value;
    }
}