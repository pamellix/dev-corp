package ru.clinic.repairs.repair.migrate;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = H2ImportApplicationContextInitializer.class)
@Import(RepairTestJwtDecoder.class)
class RepairH2ImportCreateIT {

    private static final SyntheticH2RepairFixture.Snapshot FIXTURE = initializeFixture();

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("clinic_h2_import_test");

    private static SyntheticH2RepairFixture.Snapshot initializeFixture() {
        try {
            return SyntheticH2RepairFixture.create();
        } catch (Exception ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("repair.h2-import.enabled", () -> "true");
        registry.add("repair.h2-import.file", () -> FIXTURE.h2FilePrefix().toString());
        registry.add("clinic.seed", () -> "false");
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

    @Test
    void createsRepairAfterSyntheticH2ImportWithoutNumberCollision() {
        assertEquals(FIXTURE.repairs(), jdbc.queryForObject("SELECT COUNT(*) FROM repair_request", Long.class));
        assertEquals(FIXTURE.histories(), jdbc.queryForObject("SELECT COUNT(*) FROM repair_history", Long.class));

        RestClient client = RestClient.builder().baseUrl("http://127.0.0.1:" + port).build();
        var response = client.post().uri("/api/repairs")
                .headers(headers -> {
                    headers.setBearerAuth(RepairTestJwtDecoder.RECEPTIONIST);
                    headers.set("Idempotency-Key", UUID.randomUUID().toString());
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"clinic":"Synth Import","equipment":"Device C","description":"After migrate","location":"C3"}
                        """)
                .exchange((request, httpResponse) -> new Result(
                        httpResponse.getStatusCode().value(),
                        new String(httpResponse.getBody().readAllBytes())));
        assertEquals(201, response.status(), response.body());
        String number = JsonPath.read(response.body(), "$.number");
        assertEquals("REP-" + (FIXTURE.maxRepairNumber() + 1), number);
    }

    private record Result(int status, String body) {
    }
}