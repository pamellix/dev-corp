package ru.clinic.repairs.repair.migrate;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;

import java.nio.file.Path;

final class H2ImportApplicationContextInitializer
        implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        Environment env = context.getEnvironment();
        if (!env.getProperty("repair.h2-import.enabled", Boolean.class, false)) {
            return;
        }
        String file = env.getProperty("repair.h2-import.file");
        if (file == null || file.isBlank()) {
            throw new MigrationException("repair.h2-import.file is required when import is enabled");
        }
        String url = env.getProperty("spring.datasource.url");
        String user = env.getProperty("spring.datasource.username");
        String password = env.getProperty("spring.datasource.password", "");
        try {
            new RepairH2ToPostgresMigration(Path.of(file), url, user, password, null).run();
        } catch (Exception ex) {
            throw new MigrationException("H2 import before Spring startup failed: " + ex.getMessage(), ex);
        }
    }
}