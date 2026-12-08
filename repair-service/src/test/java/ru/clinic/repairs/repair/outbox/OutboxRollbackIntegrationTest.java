package ru.clinic.repairs.repair.outbox;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ru.clinic.repairs.repair.api.RepairPayloads.CreateRepairRequest;
import ru.clinic.repairs.repair.app.RepairTransactions;
import ru.clinic.repairs.repair.support.RepairTestJwtDecoder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

@SpringBootTest
@Import(RepairTestJwtDecoder.class)
class OutboxRollbackIntegrationTest {

    @Autowired
    RepairTransactions transactions;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    RepairOutboxEvents outbox;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM outbox_events");
        jdbc.update("DELETE FROM repair_idempotency");
        jdbc.update("DELETE FROM open_equipment");
        jdbc.update("DELETE FROM repair_history");
        jdbc.update("DELETE FROM repair_request");
    }

    @Test
    void outboxFailureRollsBackRepair() {
        doThrow(new IllegalStateException("outbox down"))
                .when(outbox)
                .repairCreated(any(), any(), any());
        CreateRepairRequest request = new CreateRepairRequest(
                "Филиал", "Кресло", "Сломано", null);
        assertThrows(
                IllegalStateException.class,
                () -> transactions.create(
                        request, "receptionist", "RECEPTIONIST", UUID.randomUUID().toString()));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM repair_request", Integer.class));
    }
}