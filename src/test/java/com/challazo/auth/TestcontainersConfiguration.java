package com.challazo.auth;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Real PostgreSQL in Docker for integration tests. Import it with
 * {@code @Import(TestcontainersConfiguration.class)}; tests with the same Spring context
 * share one container. Emails go to {@link TestEmailSender}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer("postgres:16-alpine");
    }

    /** Keeps OTP emails in memory instead of sending them. */
    @Bean
    @Primary
    TestEmailSender testEmailSender() {
        return new TestEmailSender();
    }
}
