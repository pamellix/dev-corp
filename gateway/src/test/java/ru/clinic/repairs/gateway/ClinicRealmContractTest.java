package ru.clinic.repairs.gateway;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ClinicRealmContractTest {

    @Test
    void realmMatchesGatewayAndServiceContract() throws Exception {
        Path realm = Path.of("..", "infra", "keycloak", "clinic-realm.json").normalize();
        String body = Files.readString(realm);

        assertThat(body).contains("\"realm\": \"clinic\"");
        assertThat(body).contains("\"clientId\": \"clinic-gateway\"");
        assertThat(body).contains("${CLINIC_GATEWAY_CLIENT_SECRET}");
        assertThat(body).contains("${CLINIC_NOTIFY_CLIENT_SECRET}");
        assertThat(body).doesNotContain("clinic-gateway-secret");
        assertThat(body).contains("\"clientAuthenticatorType\": \"client-secret\"");
        assertThat(body).contains("\"standardFlowEnabled\": true");
        assertThat(body).contains("\"directAccessGrantsEnabled\": false");
        assertThat(body).contains("${CLINIC_DEMO_USER_PASSWORD}");
        assertThat(body).contains("http://127.0.0.1:8088/login/oauth2/code/keycloak");
        assertThat(body).doesNotContain(":18080");
        assertThat(body).contains("\"clientId\": \"clinic-notify\"");
        assertThat(body).contains("\"serviceAccountsEnabled\": true");
        assertThat(body).contains("\"NOTIFY_CALLER\"");
        assertThat(body).contains("\"RECEPTIONIST\"");
        assertThat(body).contains("\"repair-service-audience\"");
        assertThat(body).contains("\"notify-service-audience\"");
        assertThat(body).contains("\"service-account-clinic-notify\"");
        assertThat(body).contains("\"serviceAccountClientId\": \"clinic-notify\"");
        int serviceAccount = body.indexOf("\"username\": \"service-account-clinic-notify\"");
        assertThat(serviceAccount).isGreaterThan(0);
        assertThat(body.substring(serviceAccount, serviceAccount + 200)).contains("NOTIFY_CALLER");
    }
}