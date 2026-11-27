package com.barabar.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Where integration tests find MySQL.
 * With TEST_DB_URL set, they use that database (an empty schema the tests may wipe).
 * Otherwise one MySQL 8 container is started for the whole test run and shared.
 */
public final class TestDatabase {

    private static MySQLContainer container;

    private TestDatabase() {
    }

    static String externalUrl() {
        String url = System.getenv("TEST_DB_URL");
        return url == null || url.isBlank() ? null : url;
    }

    static synchronized void register(DynamicPropertyRegistry registry) {
        String external = externalUrl();
        if (external != null) {
            registry.add("spring.datasource.url", () -> external);
            registry.add("spring.datasource.username", () -> env("TEST_DB_USER", "barabar"));
            registry.add("spring.datasource.password", () -> env("TEST_DB_PASSWORD", "barabar"));
            return;
        }
        if (container == null) {
            container = new MySQLContainer("mysql:8.0");
            container.start();
        }
        registry.add("spring.datasource.url", container::getJdbcUrl);
        registry.add("spring.datasource.username", container::getUsername);
        registry.add("spring.datasource.password", container::getPassword);
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
