package ru.clinic.repairs.repair;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import ru.clinic.repairs.repair.app.NotifyClient;
import ru.clinic.repairs.repair.app.NotifyOutcome;
import ru.clinic.repairs.repair.support.RepairTestJwtDecoder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(RepairTestJwtDecoder.class)
class RepairCreatePostgresIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("clinic_repair_it");

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    NotifyClient notifyClient;

    @BeforeEach
    void notifyOk() {
        when(notifyClient.send(any(), anyString())).thenReturn(NotifyOutcome.ok());
    }

    @BeforeEach
    void simulateMigratedSequence() {
        jdbc.execute("SELECT setval('repair_number_seq', 1105, true)");
    }

    @Test
    void createsRepairWithPostgresSequenceAfterMigratedData() {
        RestClient client = RestClient.builder().baseUrl("http://127.0.0.1:" + port).build();
        String body = """
                {"clinic":"Филиал","equipment":"Стул","description":"Скрипит","location":"101"}
                """;
        var response = client.post().uri("/api/repairs")
                .headers(headers -> {
                    headers.setBearerAuth(RepairTestJwtDecoder.RECEPTIONIST);
                    headers.set("Idempotency-Key", UUID.randomUUID().toString());
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange((request, httpResponse) -> new Result(
                        httpResponse.getStatusCode().value(),
                        new String(httpResponse.getBody().readAllBytes())));
        assertEquals(201, response.status(), response.body());
        String number = JsonPath.read(response.body(), "$.number");
        assertEquals("REP-1106", number);
        assertTrue(number.matches("REP-[0-9]+"));

        var second = client.post().uri("/api/repairs")
                .headers(headers -> {
                    headers.setBearerAuth(RepairTestJwtDecoder.RECEPTIONIST);
                    headers.set("Idempotency-Key", UUID.randomUUID().toString());
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"clinic":"Филиал 2","equipment":"Стол","description":"Треснул","location":"102"}
                        """)
                .exchange((request, httpResponse) -> new Result(
                        httpResponse.getStatusCode().value(),
                        new String(httpResponse.getBody().readAllBytes())));
        assertEquals(201, second.status(), second.body());
        assertEquals("REP-1107", JsonPath.read(second.body(), "$.number"));
    }

    private record Result(int status, String body) {
    }
}