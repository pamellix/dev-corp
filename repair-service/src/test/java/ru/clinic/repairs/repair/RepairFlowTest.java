package ru.clinic.repairs.repair;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;
import ru.clinic.repairs.repair.app.NotifyClient;
import ru.clinic.repairs.repair.app.NotifyOutcome;
import ru.clinic.repairs.repair.support.RepairTestJwtDecoder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(RepairTestJwtDecoder.class)
class RepairFlowTest {

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    NotifyClient notifyClient;

    @Test
    void requestMovesThroughRolesAndKeepsOneOpenSlot() {
        when(notifyClient.send(any(), anyString())).thenReturn(NotifyOutcome.ok());
        Integer migrations = jdbc.queryForObject(
                "SELECT COUNT(*) FROM \"flyway_schema_history\" WHERE \"version\" IN ('1','2','3','4') AND \"success\" = TRUE",
                Integer.class);
        assertEquals(4, migrations);

        RestClient client = RestClient.builder().baseUrl("http://127.0.0.1:" + port).build();
        var anonymous = client.get().uri("/api/repairs").exchange((request, response) -> response.getStatusCode().value());
        assertEquals(401, anonymous);

        String key = UUID.randomUUID().toString();
        String body = """
                {"clinic":"Филиал на Ленина","equipment":"Лампа","description":"Мигает","location":"Кабинет"}
                """;
        var created = client.post().uri("/api/repairs")
                .headers(headers -> actor(headers, "receptionist", "RECEPTIONIST", key))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange((request, response) -> new HttpResult(response.getStatusCode().value(),
                        response.getHeaders().getFirst("Idempotency-Replayed"),
                        new String(response.getBody().readAllBytes())));
        assertEquals(201, created.status());
        assertEquals("false", created.replayed());
        String id = JsonPath.read(created.body(), "$.id");
        assertEquals("SUBMITTED", JsonPath.read(created.body(), "$.status"));

        var replay = client.post().uri("/api/repairs")
                .headers(headers -> actor(headers, "receptionist", "RECEPTIONIST", key))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange((request, response) -> new HttpResult(response.getStatusCode().value(),
                        response.getHeaders().getFirst("Idempotency-Replayed"),
                        new String(response.getBody().readAllBytes())));
        assertEquals(201, replay.status());
        assertEquals("true", replay.replayed());
        assertEquals(id, JsonPath.read(replay.body(), "$.id"));

        var mismatch = client.post().uri("/api/repairs")
                .headers(headers -> actor(headers, "receptionist", "RECEPTIONIST", key))
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"clinic":"Филиал на Ленина","equipment":"Лампа","description":"Другое","location":"Кабинет"}
                        """)
                .exchange((request, response) -> response.getStatusCode().value());
        assertEquals(422, mismatch);

        var busy = client.post().uri("/api/repairs")
                .headers(headers -> actor(headers, "receptionist", "RECEPTIONIST", UUID.randomUUID().toString()))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange((request, response) -> response.getStatusCode().value());
        assertEquals(409, busy);

        var forbidden = client.post().uri("/api/repairs/" + id + "/transitions")
                .headers(headers -> actor(headers, "receptionist", "RECEPTIONIST", null))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"to\":\"APPROVED\"}")
                .exchange((request, response) -> new HttpResult(response.getStatusCode().value(), null,
                        new String(response.getBody().readAllBytes())));
        assertEquals(403, forbidden.status());
        assertEquals("Этой роли нельзя выполнять такое действие", JsonPath.read(forbidden.body(), "$.message"));

        var jump = client.post().uri("/api/repairs/" + id + "/transitions")
                .headers(headers -> actor(headers, "lead", "LEAD", null))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"to\":\"DONE\"}")
                .exchange((request, response) -> response.getStatusCode().value());
        assertEquals(409, jump);

        var approved = client.post().uri("/api/repairs/" + id + "/transitions")
                .headers(headers -> actor(headers, "lead", "LEAD", null))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"to\":\"APPROVED\",\"comment\":\"Можно чинить\"}")
                .exchange((request, response) -> new HttpResult(response.getStatusCode().value(), null,
                        new String(response.getBody().readAllBytes())));
        assertEquals(200, approved.status());
        assertEquals("APPROVED", JsonPath.read(approved.body(), "$.status"));
        assertEquals("PENDING", JsonPath.read(approved.body(), "$.notificationState"));

        var started = client.post().uri("/api/repairs/" + id + "/transitions")
                .headers(headers -> actor(headers, "technician", "TECHNICIAN", null))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"to\":\"IN_PROGRESS\"}")
                .exchange((request, response) -> JsonPath.<String>read(
                        new String(response.getBody().readAllBytes()), "$.status"));
        assertEquals("IN_PROGRESS", started);

        var done = client.post().uri("/api/repairs/" + id + "/transitions")
                .headers(headers -> actor(headers, "technician", "TECHNICIAN", null))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"to\":\"DONE\"}")
                .exchange((request, response) -> response.getStatusCode().value());
        assertEquals(200, done);

        Integer open = jdbc.queryForObject(
                "SELECT COUNT(*) FROM open_equipment WHERE request_id = ?", Integer.class, id);
        assertEquals(0, open);
        assertFalse(jdbc.queryForObject("SELECT COUNT(*) FROM repair_request WHERE id = ?", Integer.class, id) == 0);
    }

    private static void actor(org.springframework.http.HttpHeaders headers, String name, String role, String key) {
        headers.setBearerAuth(switch (role) {
            case "RECEPTIONIST" -> RepairTestJwtDecoder.RECEPTIONIST;
            case "LEAD" -> RepairTestJwtDecoder.LEAD;
            case "TECHNICIAN" -> RepairTestJwtDecoder.TECHNICIAN;
            default -> throw new IllegalArgumentException(role);
        });
        if (key != null) {
            headers.set("Idempotency-Key", key);
        }
    }

    private record HttpResult(int status, String replayed, String body) {
    }
}
