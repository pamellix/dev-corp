package ru.clinic.repairs.notify.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

@Configuration
public class NotifyDataConfiguration {

    @Bean
    @ConditionalOnMissingBean(DataSource.class)
    DataSource notifyDataSource(
            @Value("${spring.datasource.url:jdbc:postgresql://127.0.0.1:5432/clinic}") String url,
            @Value("${spring.datasource.username:clinic}") String username,
            @Value("${spring.datasource.password:${CLINIC_DB_PASSWORD}}") String password) {
        if (password == null || password.isBlank()) {
            throw new IllegalStateException(
                    "Set spring.datasource.password or CLINIC_DB_PASSWORD for notify-service datasource");
        }
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(url);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        if (url.contains(":h2:")) {
            dataSource.setConnectionInitSql("CREATE SCHEMA IF NOT EXISTS notify");
        } else {
            dataSource.setConnectionInitSql("SET search_path TO notify, public");
        }
        return dataSource;
    }

    @Bean
    JdbcTemplate notifyJdbcTemplate(DataSource notifyDataSource) {
        return new JdbcTemplate(notifyDataSource);
    }
}