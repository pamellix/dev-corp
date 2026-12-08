package ru.clinic.repairs.notify;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import ru.clinic.repairs.notify.support.NotifyTestJwtDecoder;
import ru.clinic.repairs.repair.RepairApplication;
import ru.clinic.repairs.repair.api.RepairPayloads.CreateRepairRequest;
import ru.clinic.repairs.repair.app.RepairTransactions;
import ru.clinic.repairs.repair.outbox.OutboxRelay;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@Testcontainers(disabledWithoutDocker = true)
class ClinicOutboxInboxEndToEndIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName("clinic_e2e");

    @Container
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3.13-management-alpine");

    static ConfigurableApplicationContext notifyApp;
    static ConfigurableApplicationContext repairApp;

    @BeforeAll
    static void startApps() {
        String jdbcUrl = POSTGRES.getJdbcUrl();
        String dbUser = POSTGRES.getUsername();
        String dbPassword = POSTGRES.getPassword();

        Map<String, Object> sharedData = new HashMap<>();
        sharedData.put("spring.datasource.url", jdbcUrl);
        sharedData.put("spring.datasource.username", dbUser);
        sharedData.put("spring.datasource.password", dbPassword);
        sharedData.put("spring.datasource.driver-class-name", "org.postgresql.Driver");
        sharedData.put("spring.rabbitmq.host", RABBIT.getHost());
        sharedData.put("spring.rabbitmq.port", RABBIT.getAmqpPort());
        sharedData.put("spring.rabbitmq.username", RABBIT.getAdminUsername());
        sharedData.put("spring.rabbitmq.password", RABBIT.getAdminPassword());
        sharedData.put("server.port", 0);
        sharedData.put("management.server.port", 0);
        sharedData.put(
                "spring.security.oauth2.resourceserver.jwt.issuer-uri",
                "http://127.0.0.1:8085/realms/clinic");

        Map<String, Object> notifyOverrides = new HashMap<>(sharedData);
        notifyOverrides.put("clinic.notify.messaging.enabled", true);
        notifyOverrides.put("spring.flyway.schemas", "notify");
        notifyOverrides.put("spring.flyway.default-schema", "notify");
        notifyOverrides.put("spring.flyway.create-schemas", true);
        notifyOverrides.put("spring.flyway.locations", "classpath:e2e-notify-migration");

        Map<String, Object> repairOverrides = new HashMap<>(sharedData);
        repairOverrides.put("spring.flyway.default-schema", "public");
        repairOverrides.put("spring.flyway.schemas", "public");
        repairOverrides.put("spring.flyway.create-schemas", false);
        repairOverrides.put("spring.flyway.locations", "classpath:e2e-repair-migration");
        repairOverrides.put("clinic.outbox.relay.enabled", true);
        repairOverrides.put("spring.task.scheduling.enabled", false);
        repairOverrides.put("clinic.notification-delivery.enabled", false);
        repairOverrides.put("clinic.seed", false);
        repairOverrides.put("clinic.notify-url", "http://127.0.0.1:9");
        repairOverrides.put("clinic.connect-timeout", "200ms");
        repairOverrides.put("clinic.read-timeout", "200ms");
        repairOverrides.put("clinic.retry-budget", "1s");
        repairOverrides.put("clinic.retry-wait", "10ms");
        repairOverrides.put(
                "spring.security.oauth2.client.provider.keycloak.token-uri",
                "http://127.0.0.1:8085/realms/clinic/protocol/openid-connect/token");
        repairOverrides.put(
                "spring.security.oauth2.client.registration.clinic-notify.provider", "keycloak");
        repairOverrides.put(
                "spring.security.oauth2.client.registration.clinic-notify.client-id", "clinic-notify");
        repairOverrides.put(
                "spring.security.oauth2.client.registration.clinic-notify.client-secret",
                "clinic-notify-secret");
        repairOverrides.put(
                "spring.security.oauth2.client.registration.clinic-notify.authorization-grant-type",
                "client_credentials");
        repairOverrides.put("spring.security.oauth2.client.registration.clinic-notify.scope", "openid");
        repairOverrides.put("clinic.resilience.window-size", 10);
        repairOverrides.put("clinic.resilience.minimum-calls", 5);
        repairOverrides.put("clinic.resilience.failure-threshold-percent", 50);
        repairOverrides.put("clinic.resilience.open-wait", "10s");
        repairOverrides.put("clinic.resilience.half-open-calls", 2);
        repairOverrides.put("clinic.resilience.max-concurrent-calls", 4);
        repairOverrides.put("clinic.resilience.limit-for-period", 1000);
        repairOverrides.put("clinic.resilience.limit-refresh-period", "1s");

        repairApp = new SpringApplicationBuilder(RepairApplication.class)
                .environment(environmentWithOverrides(repairOverrides))
                .initializers(context -> context.getBeanFactory().registerSingleton("jwtDecoder", repairJwtDecoder()))
                .run();

        notifyApp = new SpringApplicationBuilder(NotifyApplication.class, NotifyTestJwtDecoder.class)
                .environment(environmentWithOverrides(notifyOverrides))
                .run();
    }

    @AfterAll
    static void stopApps() {
        if (repairApp != null) {
            repairApp.close();
        }
        if (notifyApp != null) {
            notifyApp.close();
        }
    }

    @BeforeEach
    void clean() {
        JdbcTemplate repairJdbc = repairApp.getBean(JdbcTemplate.class);
        JdbcTemplate notifyJdbc = notifyApp.getBean(JdbcTemplate.class);
        repairJdbc.update("DELETE FROM outbox_events");
        repairJdbc.update("DELETE FROM repair_history");
        repairJdbc.update("DELETE FROM repair_idempotency");
        repairJdbc.update("DELETE FROM open_equipment");
        repairJdbc.update("DELETE FROM repair_request");
        notifyJdbc.update("DELETE FROM notify.audit_entries");
        notifyJdbc.update("DELETE FROM notify.processed_messages");
        repairApp.getBean(RabbitAdmin.class).initialize();
        notifyApp.getBean(RabbitAdmin.class).initialize();
    }

    @Test
    void brokerOutageAfterCommitDeliversSingleAuditRow() {
        RepairTransactions transactions = repairApp.getBean(RepairTransactions.class);
        OutboxRelay relay = repairApp.getBean(OutboxRelay.class);
        JdbcTemplate repairJdbc = repairApp.getBean(JdbcTemplate.class);
        JdbcTemplate notifyJdbc = notifyApp.getBean(JdbcTemplate.class);

        transactions.create(
                new CreateRepairRequest("Clinic", "Device", "Broken", null),
                "actor",
                "RECEPTIONIST",
                UUID.randomUUID().toString());
        UUID eventId = repairJdbc.queryForObject("SELECT id FROM outbox_events LIMIT 1", UUID.class);
        assertNull(repairJdbc.queryForObject("SELECT published_at FROM outbox_events WHERE id = ?", Object.class, eventId));

        pointRepairBrokerAtClosedPort();
        relay.publishPending();
        assertNull(repairJdbc.queryForObject("SELECT published_at FROM outbox_events WHERE id = ?", Object.class, eventId));

        pointRepairBrokerAtContainer();
        await()
                .atMost(Duration.ofSeconds(30))
                .pollInterval(Duration.ofMillis(500))
                .ignoreExceptions()
                .until(() -> {
                    refreshBroker(repairApp);
                    refreshBroker(notifyApp);
                    return true;
                });

        await()
                .atMost(Duration.ofSeconds(40))
                .pollInterval(Duration.ofMillis(500))
                .until(() -> {
                    repairJdbc.update(
                            "UPDATE outbox_events SET next_attempt_at = CURRENT_TIMESTAMP WHERE id = ?",
                            eventId);
                    relay.publishPending();
                    return repairJdbc.queryForObject(
                            "SELECT published_at IS NOT NULL FROM outbox_events WHERE id = ?",
                            Boolean.class,
                            eventId);
                });

        await()
                .atMost(Duration.ofSeconds(20))
                .until(() -> notifyJdbc.queryForObject("SELECT COUNT(*) FROM notify.audit_entries", Integer.class) == 1);

        assertEquals(1, notifyJdbc.queryForObject("SELECT COUNT(*) FROM notify.processed_messages", Integer.class));

        repairJdbc.update("UPDATE outbox_events SET next_attempt_at = CURRENT_TIMESTAMP WHERE id = ?", eventId);
        relay.publishPending();

        await()
                .atMost(Duration.ofSeconds(5))
                .pollDelay(Duration.ofMillis(800))
                .until(() -> true);
        assertEquals(1, notifyJdbc.queryForObject("SELECT COUNT(*) FROM notify.audit_entries", Integer.class));
    }

    private static ConfigurableEnvironment environmentWithOverrides(Map<String, Object> overrides) {
        ConfigurableEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("clinicE2e", overrides));
        return environment;
    }

    private static JwtDecoder repairJwtDecoder() {
        return token -> Jwt.withTokenValue("it")
                .header("alg", "none")
                .issuer("http://127.0.0.1:8085/realms/clinic")
                .subject("it")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600))
                .claim("aud", List.of("repair-service"))
                .build();
    }

    private static void refreshBroker(ConfigurableApplicationContext app) {
        ConnectionFactory connectionFactory = app.getBean(ConnectionFactory.class);
        if (connectionFactory instanceof CachingConnectionFactory caching) {
            caching.resetConnection();
        }
        app.getBean(RabbitAdmin.class).initialize();
    }

    private CachingConnectionFactory repairOutboxConnectionFactory() {
        RabbitTemplate template = repairApp.getBean("repairOutboxRabbitTemplate", RabbitTemplate.class);
        return (CachingConnectionFactory) template.getConnectionFactory();
    }

    private void pointRepairBrokerAtClosedPort() {
        CachingConnectionFactory connectionFactory = repairOutboxConnectionFactory();
        connectionFactory.setAddresses("127.0.0.1:59999");
        connectionFactory.destroy();
    }

    private void pointRepairBrokerAtContainer() {
        CachingConnectionFactory connectionFactory = repairOutboxConnectionFactory();
        connectionFactory.setAddresses(RABBIT.getHost() + ":" + RABBIT.getAmqpPort());
        connectionFactory.destroy();
        repairApp.getBean(RabbitAdmin.class).initialize();
    }
}