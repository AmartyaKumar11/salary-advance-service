package com.example.salaryadvance.support;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;

/**
 * Base for tests that need real MySQL/InnoDB semantics (locking, REPEATABLE READ snapshots, Flyway).
 * Run with {@code ./mvnw verify -Pmysql-tests} (Docker required); excluded from the default build.
 */
@Tag("mysql")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("mysql-it")
public abstract class AbstractMySqlIntegrationTest {

    // Singleton container: started once per JVM and shared by every subclass (Ryuk removes it at exit).
    // Same config in every subclass, so Spring also reuses one cached application context.
    protected static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("salary_advance")
            .withUsername("salary_app")
            .withPassword("salary_app_test_pw");

    static {
        MYSQL.start();
    }

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
    }

    /** Root connection (outside the app pool) for diagnostics such as information_schema.innodb_trx. */
    protected static Connection rootConnection() throws SQLException {
        return DriverManager.getConnection(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword());
    }
}
