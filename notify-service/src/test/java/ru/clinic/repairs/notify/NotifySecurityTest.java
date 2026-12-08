package ru.clinic.repairs.notify;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import ru.clinic.repairs.notify.support.NotifyTestJwtDecoder;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(NotifyTestJwtDecoder.class)
class NotifySecurityTest {

    @LocalServerPort
    int port;

    @Test
    void rejectsMissingToken() {
        assertEquals(401, post(null, "{\"repairId\":\"00000000-0000-0000-0000-000000000001\"}"));
    }

    @Test
    void rejectsWrongAudience() {
        assertEquals(401, post(NotifyTestJwtDecoder.WRONG_AUDIENCE,
                "{\"repairId\":\"00000000-0000-0000-0000-000000000001\"}"));
    }

    @Test
    void rejectsHumanTokenWithoutNotifyCaller() {
        assertEquals(403, post(NotifyTestJwtDecoder.HUMAN,
                "{\"repairId\":\"00000000-0000-0000-0000-000000000001\"}"));
    }

    @Test
    void acceptsNotifyCaller() {
        assertEquals(200, post(NotifyTestJwtDecoder.CALLER,
                "{\"repairId\":\"00000000-0000-0000-0000-000000000001\",\"equipment\":\"X\"}"));
    }

    private int post(String token, String body) {
        RestClient.RequestBodySpec spec = client().post().uri("/api/notifications")
                .header("Idempotency-Key", "key")
                .contentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            spec = spec.headers(headers -> headers.setBearerAuth(token));
        }
        return spec.body(body).exchange((request, response) -> response.getStatusCode().value());
    }

    private RestClient client() {
        return RestClient.builder().baseUrl("http://127.0.0.1:" + port).build();
    }
}