package ru.clinic.repairs.gateway.keycloak;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@Testcontainers(disabledWithoutDocker = true)
class ClinicKeycloakRealmTest {

    private static final String REDIRECT_URI = "http://127.0.0.1:8088/login/oauth2/code/keycloak";
    private static final ObjectMapper JSON = new ObjectMapper();

    @BeforeAll
    static void renderRealm() throws Exception {
        requiredEnv("CLINIC_GATEWAY_CLIENT_SECRET");
        requiredEnv("CLINIC_NOTIFY_CLIENT_SECRET");
        requiredEnv("CLINIC_DEMO_USER_PASSWORD");
        Path root = Path.of("..").toAbsolutePath().normalize();
        ProcessBuilder builder = new ProcessBuilder("bash", root.resolve("infra/keycloak/render-realm.sh").toString())
                .directory(root.toFile())
                .redirectErrorStream(true);
        builder.environment().put("CLINIC_GATEWAY_CLIENT_SECRET", requiredEnv("CLINIC_GATEWAY_CLIENT_SECRET"));
        builder.environment().put("CLINIC_NOTIFY_CLIENT_SECRET", requiredEnv("CLINIC_NOTIFY_CLIENT_SECRET"));
        builder.environment().put("CLINIC_DEMO_USER_PASSWORD", requiredEnv("CLINIC_DEMO_USER_PASSWORD"));
        Process process = builder.start();
        if (!process.waitFor(30, TimeUnit.SECONDS) || process.exitValue() != 0) {
            throw new IllegalStateException("render-realm.sh failed");
        }
    }

    @Container
    @SuppressWarnings("resource")
    static GenericContainer<?> keycloak = new GenericContainer<>("quay.io/keycloak/keycloak:26.0")
            .withExposedPorts(8080)
            .withEnv("KEYCLOAK_ADMIN", "admin")
            .withEnv("KEYCLOAK_ADMIN_PASSWORD", "admin")
            .withCommand("start-dev", "--import-realm")
            .withCopyFileToContainer(
                    MountableFile.forHostPath(
                            Path.of("..", ".run", "clinic-realm.json").toAbsolutePath().normalize()),
                    "/opt/keycloak/data/import/clinic-realm.json")
            .waitingFor(Wait.forHttp("/realms/clinic").forPort(8080).withStartupTimeout(Duration.ofMinutes(3)));

    @Test
    void importedRealmIssuesExpectedTokens() throws Exception {
        String base = "http://localhost:" + keycloak.getMappedPort(8080);
        String issuer = base + "/realms/clinic";

        JsonNode serviceToken = tokenClientCredentials(base);
        JsonNode serviceClaims = decodeJwtPayload(serviceToken.path("access_token").asText());
        assertThat(audiences(serviceClaims)).contains("notify-service");
        assertThat(realmRoles(serviceClaims)).contains("NOTIFY_CALLER");
        assertThat(serviceClaims.path("preferred_username").asText(""))
                .isEqualTo("service-account-clinic-notify");

        String accessToken = authorizationCodeAccessToken(base);
        JsonNode userClaims = decodeJwtPayload(accessToken);
        assertThat(userClaims.path("iss").asText()).isEqualTo(issuer);
        assertThat(audiences(userClaims)).contains("repair-service");
        assertThat(realmRoles(userClaims)).contains("RECEPTIONIST");
        assertThat(realmRoles(userClaims)).doesNotContain("NOTIFY_CALLER");
    }

    private static JsonNode tokenClientCredentials(String base) throws Exception {
        String body = form(
                "grant_type", "client_credentials",
                "client_id", "clinic-notify",
                "client_secret", requiredEnv("CLINIC_NOTIFY_CLIENT_SECRET"));
        HttpResponse<String> response = httpClient().send(HttpRequest.newBuilder()
                .uri(URI.create(base + "/realms/clinic/protocol/openid-connect/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static String authorizationCodeAccessToken(String base) throws Exception {
        String authUrl = base + "/realms/clinic/protocol/openid-connect/auth"
                + "?client_id=clinic-gateway"
                + "&response_type=code"
                + "&scope=openid"
                + "&redirect_uri=" + enc(REDIRECT_URI);

        HttpClient client = httpClient();
        HttpResponse<String> step1 = client.send(follow(authUrl), HttpResponse.BodyHandlers.ofString());
        String loginPage = step1.statusCode() == 200 ? step1.body() : fetchBody(client, step1);

        String action = formAction(loginPage);
        String loginPost = form("username", "receptionist", "password", requiredEnv("CLINIC_DEMO_USER_PASSWORD"));
        HttpResponse<String> step2 = client.send(HttpRequest.newBuilder()
                .uri(URI.create(action))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(loginPost))
                .build(), HttpResponse.BodyHandlers.ofString());
        String code = extractCode(step2);

        String tokenBody = form(
                "grant_type", "authorization_code",
                "client_id", "clinic-gateway",
                "client_secret", requiredEnv("CLINIC_GATEWAY_CLIENT_SECRET"),
                "redirect_uri", REDIRECT_URI,
                "code", code);
        HttpResponse<String> tokenResponse = client.send(HttpRequest.newBuilder()
                .uri(URI.create(base + "/realms/clinic/protocol/openid-connect/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(tokenBody))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(tokenResponse.statusCode()).isEqualTo(200);
        return JSON.readTree(tokenResponse.body()).path("access_token").asText();
    }

    private static HttpRequest follow(String url) {
        return HttpRequest.newBuilder().uri(URI.create(url)).GET().build();
    }

    private static String fetchBody(HttpClient client, HttpResponse<String> response) throws Exception {
        if (response.statusCode() == 200) {
            return response.body();
        }
        String location = response.headers().firstValue("location").orElseThrow();
        HttpResponse<String> next = client.send(follow(location), HttpResponse.BodyHandlers.ofString());
        assertThat(next.statusCode()).isEqualTo(200);
        return next.body();
    }

    private static String extractCode(HttpResponse<String> response) throws Exception {
        String location = response.headers().firstValue("location").orElse(null);
        if (location == null && (response.statusCode() == 302 || response.statusCode() == 303)) {
            location = response.headers().firstValue("Location").orElse(null);
        }
        if (location == null) {
            Matcher inBody = Pattern.compile("code=([^&\"']+)").matcher(response.body());
            if (inBody.find()) {
                return inBody.group(1);
            }
            throw new IllegalStateException("authorization code not found, status=" + response.statusCode());
        }
        if (location.contains("code=")) {
            return location.replaceAll(".*[?&]code=([^&]+).*", "$1");
        }
        HttpClient client = httpClient();
        HttpResponse<String> next = client.send(follow(location), HttpResponse.BodyHandlers.ofString());
        return extractCode(next);
    }

    private static String formAction(String html) {
        Matcher matcher = Pattern.compile("action=\"([^\"]+)\"").matcher(html);
        if (!matcher.find()) {
            throw new IllegalStateException("login form action not found");
        }
        return matcher.group(1).replace("&amp;", "&");
    }

    private static JsonNode decodeJwtPayload(String jwt) throws Exception {
        String[] parts = jwt.split("\\.");
        assertThat(parts).hasSizeGreaterThanOrEqualTo(2);
        byte[] json = Base64.getUrlDecoder().decode(parts[1]);
        return JSON.readTree(json);
    }

    private static Set<String> audiences(JsonNode claims) {
        Set<String> out = new HashSet<>();
        JsonNode aud = claims.get("aud");
        if (aud == null) {
            return out;
        }
        if (aud.isArray()) {
            aud.forEach(node -> out.add(node.asText()));
        } else {
            out.add(aud.asText());
        }
        return out;
    }

    private static Set<String> realmRoles(JsonNode claims) {
        Set<String> out = new HashSet<>();
        JsonNode realmAccess = claims.get("realm_access");
        if (realmAccess != null && realmAccess.has("roles")) {
            realmAccess.get("roles").forEach(node -> out.add(node.asText()));
        }
        return out;
    }

    private static String form(String... pairs) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) {
            if (i > 0) {
                builder.append('&');
            }
            builder.append(enc(pairs[i])).append('=').append(enc(pairs[i + 1]));
        }
        return builder.toString();
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        assumeTrue(value != null && !value.isBlank(), name + " not set");
        return value;
    }

    private static HttpClient httpClient() {
        return HttpClient.newBuilder()
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }
}