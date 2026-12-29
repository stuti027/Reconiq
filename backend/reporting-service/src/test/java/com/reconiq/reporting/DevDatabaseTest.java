package com.reconiq.reporting;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Marks a test that runs against the throwaway test database (backend/reporting-service/dev/), through the
 * read-only role, with the whole application started. Skipped unless REPORTING_IT_DB_URL is set, so a plain
 * `mvn package` needs no database:
 *
 *   docker compose -f backend/reporting-service/dev/docker-compose.test-db.yml up -d --wait
 *   $env:REPORTING_IT_DB_URL = "jdbc:postgresql://127.0.0.1:55433/reconiq_db"; mvn package
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@EnabledIfEnvironmentVariable(named = "REPORTING_IT_DB_URL", matches = ".+")
@SpringBootTest(properties = "spring.datasource.url=${REPORTING_IT_DB_URL}")
@AutoConfigureMockMvc
public @interface DevDatabaseTest {
}
