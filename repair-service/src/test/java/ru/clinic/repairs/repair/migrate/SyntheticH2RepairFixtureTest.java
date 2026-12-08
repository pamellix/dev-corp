package ru.clinic.repairs.repair.migrate;

import org.junit.jupiter.api.Test;

import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SyntheticH2RepairFixtureTest {

    @Test
    void buildsPreV3H2WithExpectedCounts() throws Exception {
        SyntheticH2RepairFixture.Snapshot snapshot = SyntheticH2RepairFixture.create();
        String url = "jdbc:h2:file:" + snapshot.h2FilePrefix() + ";ACCESS_MODE_DATA=r;MODE=PostgreSQL";
        try (var h2 = DriverManager.getConnection(url, "sa", "");
             Statement st = h2.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM repair_request")) {
                rs.next();
                assertEquals(2L, rs.getLong(1));
            }
            try (ResultSet rs = st.executeQuery("SELECT MAX(request_number) FROM repair_request")) {
                rs.next();
                assertEquals(1105L, RepairH2ToPostgresMigration.parseSequenceNumber(rs.getString(1)));
            }
        }
    }
}