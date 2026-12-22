package com.example.csvbatch;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Runs the same end-to-end contract against the production database dialect.
 */
@Testcontainers
@EnabledIfEnvironmentVariable(named = "RUN_POSTGRES_TESTS", matches = "true")
class PostgresIntegrationTest extends JobIntegrationTest {
    @org.junit.jupiter.api.Test
    @Override
    void conflictsAndChainsFailBeforeUpdates() throws Exception {
        super.conflictsAndChainsFailBeforeUpdates();
    }

    @org.junit.jupiter.api.Test
    @Override
    void reportsOneDeterministicPairAmongSeveralConflicts() throws Exception {
        super.reportsOneDeterministicPairAmongSeveralConflicts();
    }

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }
}
