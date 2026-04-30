package com.etl.assignment.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import javax.sql.DataSource;

@Configuration
public class DataSourceConfig {

    @Bean
    public DataSource dataSource() {
        String url = String.format("jdbc:postgresql://%s:%s/%s",
                requireEnv("DB_HOST"),
                requireEnv("DB_PORT"),
                requireEnv("DB_NAME"));
        return new SingleConnectionDataSource(url, requireEnv("DB_USER"), System.getenv().getOrDefault("DB_PASSWORD", ""), true);
    }

    @Bean
    public JdbcTemplate jdbcTemplate(DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    private String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Required environment variable not set: " + name);
        }
        return value;
    }
}
