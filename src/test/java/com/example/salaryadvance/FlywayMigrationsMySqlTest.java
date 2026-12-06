package com.example.salaryadvance;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.salaryadvance.support.AbstractMySqlIntegrationTest;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class FlywayMigrationsMySqlTest extends AbstractMySqlIntegrationTest {

    private static final String PUBLIC_PASSWORD_HASH = "$2a$10$92IXUNpkjO0rOQ5byMi.Ye4oKoEa3Ro9llC/.og/at2.uheWG/igi";

    @Autowired
    private Flyway flyway;
    @Autowired
    private Environment environment;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void freshDatabaseAppliesV1ToV5AndHibernateValidates() {
        // The context only starts if Hibernate's ddl-auto=validate accepts the migrated schema.
        assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");

        List<MigrationInfo> applied = List.of(flyway.info().applied());
        assertThat(applied).extracting(m -> m.getVersion().getVersion()).containsExactly("1", "2", "3", "4", "5");
        assertThat(applied).allSatisfy(m -> assertThat(m.getState()).isEqualTo(MigrationState.SUCCESS));
        assertThat(flyway.info().pending()).isEmpty();
        flyway.validate();

        String systemHash = jdbcTemplate.queryForObject(
                "SELECT password_hash FROM users WHERE email = 'system@salary-advance.local'", String.class);
        assertThat(systemHash).startsWith("$2a$10$").isNotEqualTo(PUBLIC_PASSWORD_HASH);
    }

    @Test
    void upgradeFromV1WithLegacyDataMigratesEmployersAndSystemActor() throws Exception {
        String db = "upgrade_" + System.nanoTime();
        try (Connection root = rootConnection(); Statement st = root.createStatement()) {
            st.execute("CREATE DATABASE " + db);
        }
        try {
            DriverManagerDataSource ds = new DriverManagerDataSource(
                    "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(3306) + "/" + db
                            + "?useSSL=false&allowPublicKeyRetrieval=true",
                    "root",
                    MYSQL.getPassword());
            Flyway.configure().dataSource(ds).locations("classpath:db/migration").target("1").load().migrate();

            JdbcTemplate legacy = new JdbcTemplate(ds);
            legacy.update("INSERT INTO users (email, password_hash, role, created_at) VALUES"
                    + " ('a@x.com','h','EMPLOYEE',UTC_TIMESTAMP(6)), ('b@x.com','h','EMPLOYEE',UTC_TIMESTAMP(6)),"
                    + " ('c@x.com','h','EMPLOYEE',UTC_TIMESTAMP(6))");
            legacy.update("INSERT INTO employees (user_id, employer_name, employee_code, full_name, monthly_salary,"
                    + " active, created_at) SELECT id, CASE email WHEN 'c@x.com' THEN 'Globex' ELSE 'Acme' END,"
                    + " email, email, 10000.00, TRUE, UTC_TIMESTAMP(6) FROM users");

            Flyway latest = Flyway.configure().dataSource(ds).locations("classpath:db/migration").load();
            latest.migrate();
            latest.validate();

            assertThat(latest.info().current().getVersion().getVersion()).isEqualTo("5");
            List<Map<String, Object>> employers = legacy.queryForList("SELECT name FROM employers ORDER BY name");
            assertThat(employers).extracting(r -> r.get("name")).containsExactly("Acme", "Globex");
            assertThat(legacy.queryForObject(
                    "SELECT COUNT(*) FROM employees e JOIN employers m ON m.id = e.employer_id"
                            + " JOIN users u ON u.id = e.user_id"
                            + " WHERE (u.email = 'c@x.com' AND m.name = 'Globex')"
                            + " OR (u.email <> 'c@x.com' AND m.name = 'Acme')",
                    Integer.class)).as("every employee mapped to its old employer").isEqualTo(3);
            assertThat(legacy.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = ?"
                            + " AND table_name = 'employees' AND column_name = 'employer_name'",
                    Integer.class, db)).as("employer_name dropped").isZero();
            assertThat(legacy.queryForObject(
                    "SELECT password_hash FROM users WHERE email = 'system@salary-advance.local'", String.class))
                    .as("V4 replaced the V2 hash").isNotEqualTo(PUBLIC_PASSWORD_HASH);
        } finally {
            try (Connection root = rootConnection(); Statement st = root.createStatement()) {
                st.execute("DROP DATABASE IF EXISTS " + db);
            }
        }
    }
}
