package ru.clinic.repairs.repair.migrate;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = H2ImportApplicationContextInitializer.class)
@Import(RepairTestJwtDecoder.class)
@EnabledIf("ru.clinic.repairs.repair.migrate.RepairH2LocalImportIT#localH2Present")
class RepairH2LocalImportIT {

    private static final Path H2_FILE = Path.of("..", "data", "repair").normalize();

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("clinic_h2_local_import_test");

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("repair.h2-import.enabled", () -> "true");
        registry.add("repair.h2-import.file", () -> H2_FILE.toString());
        registry.add("clinic.seed", () -> "false");
    }

    static boolean localH2Present() {
        return Files.exists(H2_FILE.resolveSibling("repair.mv.db"));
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
    void createsRepairAfterLocalH2ImportWithoutNumberCollision() throws Exception {
        long maxImported = RepairH2ToPostgresMigration.maxImportedRepairNumber(
                java.sql.DriverManager.getConnection(
                        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        assertEquals(8, jdbc.queryForObject("SELECT COUNT(*) FROM repair_request", Long.class));
        assertEquals(13, jdbc.queryForObject("SELECT COUNT(*) FROM repair_history", Long.class));

        RestClient client = RestClient.builder().baseUrl("http://127.0.0.1:" + port).build();
        var response = client.post().uri("/api/repairs")
                .headers(headers -> {
                    headers.setBearerAuth(RepairTestJwtDecoder.RECEPTIONIST);
                    headers.set("Idempotency-Key", UUID.randomUUID().toString());
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"clinic":"Local Import","equipment":"Unique Device","description":"After local migrate","location":"Z"}
                        """)
                .exchange((request, httpResponse) -> new Result(
                        httpResponse.getStatusCode().value(),
                        new String(httpResponse.getBody().readAllBytes())));
        assertEquals(201, response.status(), response.body());
        assertEquals("REP-" + (maxImported + 1), JsonPath.read(response.body(), "$.number"));
    }

    private record Result(int status, String body) {
    }
}