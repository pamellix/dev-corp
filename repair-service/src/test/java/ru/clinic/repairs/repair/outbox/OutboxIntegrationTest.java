package ru.clinic.repairs.repair.outbox;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import ru.clinic.repairs.repair.api.RepairPayloads.CreateRepairRequest;
import ru.clinic.repairs.repair.app.RepairTransactions;
import ru.clinic.repairs.repair.support.RepairTestJwtDecoder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
@Import(RepairTestJwtDecoder.class)
class OutboxIntegrationTest {

    @Autowired
    RepairTransactions transactions;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void createAppendsOutboxOnceAndReplayDoesNotDuplicate() {
        CreateRepairRequest request = new CreateRepairRequest(
                "Филиал", "Насос", "Течёт", "Подвал");
        String key = UUID.randomUUID().toString();
        transactions.create(request, "receptionist", "RECEPTIONIST", key);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM repair_request", Integer.class));

        transactions.create(request, "receptionist", "RECEPTIONIST", key);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM repair_request", Integer.class));
    }
}