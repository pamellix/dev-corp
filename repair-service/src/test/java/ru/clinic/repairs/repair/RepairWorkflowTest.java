package ru.clinic.repairs.repair;

import org.junit.jupiter.api.Test;
import ru.clinic.repairs.repair.domain.RepairStatus;
import ru.clinic.repairs.repair.domain.RepairWorkflow;
import ru.clinic.repairs.repair.domain.TransitionDenied;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepairWorkflowTest {

    @Test
    void leadApprovesAndTechnicianFinishes() {
        RepairWorkflow.check(RepairStatus.SUBMITTED, RepairStatus.APPROVED, "LEAD", null);
        RepairWorkflow.check(RepairStatus.APPROVED, RepairStatus.IN_PROGRESS, "TECHNICIAN", null);
        RepairWorkflow.check(RepairStatus.IN_PROGRESS, RepairStatus.DONE, "TECHNICIAN", null);
        assertTrue(RepairWorkflow.terminal(RepairStatus.DONE));
        assertTrue(RepairWorkflow.terminal(RepairStatus.REJECTED));
        assertTrue(RepairWorkflow.terminal(RepairStatus.CANCELLED));
    }

    @Test
    void illegalJumpAndWrongRoleAndMissingComment() {
        TransitionDenied jump = assertThrows(TransitionDenied.class,
                () -> RepairWorkflow.check(RepairStatus.SUBMITTED, RepairStatus.DONE, "LEAD", null));
        assertEquals("ILLEGAL", jump.code());

        TransitionDenied role = assertThrows(TransitionDenied.class,
                () -> RepairWorkflow.check(RepairStatus.SUBMITTED, RepairStatus.APPROVED, "TECHNICIAN", null));
        assertEquals("ROLE", role.code());

        TransitionDenied comment = assertThrows(TransitionDenied.class,
                () -> RepairWorkflow.check(RepairStatus.SUBMITTED, RepairStatus.REJECTED, "LEAD", " "));
        assertEquals("COMMENT", comment.code());

        assertEquals(RepairStatus.CANCELLED, RepairWorkflow.allowed(RepairStatus.APPROVED, "ADMIN").get(0));
        assertTrue(RepairWorkflow.allowed(RepairStatus.SUBMITTED, "RECEPTIONIST").isEmpty());
    }
}
