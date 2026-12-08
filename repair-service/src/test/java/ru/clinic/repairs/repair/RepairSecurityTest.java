package ru.clinic.repairs.repair;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;
import ru.clinic.repairs.repair.app.NotifyClient;
import ru.clinic.repairs.repair.support.RepairTestJwtDecoder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(RepairTestJwtDecoder.class)
class RepairSecurityTest {

    @LocalServerPort
    int port;

    @MockitoBean
    NotifyClient notifyClient;

    @Test
    void rejectsMissingToken() {
        int status = client().get().uri("/api/repairs")
                .exchange((request, response) -> response.getStatusCode().value());
        assertEquals(401, status);
    }

    @Test
    void rejectsWrongAudience() {
        int status = client().get().uri("/api/repairs")
                .headers(headers -> headers.setBearerAuth(RepairTestJwtDecoder.WRONG_AUDIENCE))
                .exchange((request, response) -> response.getStatusCode().value());
        assertEquals(401, status);
    }

    @Test
    void rejectsValidTokenWithoutHumanRole() {
        int status = client().get().uri("/api/repairs")
                .headers(headers -> headers.setBearerAuth(RepairTestJwtDecoder.NO_ROLES))
                .exchange((request, response) -> response.getStatusCode().value());
        assertEquals(403, status);
    }

    @Test
    void ignoresSpoofedActorHeaders() {
        String body = client().post().uri("/api/repairs")
                .headers(headers -> {
                    headers.setBearerAuth(RepairTestJwtDecoder.RECEPTIONIST);
                    headers.set("X-Actor", "admin");
                    headers.set("X-Actor-Role", "ADMIN");
                    headers.set("Idempotency-Key", UUID.randomUUID().toString());
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"clinic":"A","equipment":"B","description":"C","location":"D"}
                        """)
                .exchange((request, response) -> new String(response.getBody().readAllBytes()));
        assertEquals("receptionist", JsonPath.read(body, "$.createdBy"));
    }

    private RestClient client() {
        return RestClient.builder().baseUrl("http://127.0.0.1:" + port).build();
    }
}