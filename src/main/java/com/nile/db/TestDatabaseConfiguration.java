package com.nile.db;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
@Profile("test")
class TestDatabaseConfiguration {
    private static final Pattern TEST_URL = Pattern.compile(
            "jdbc:mysql://(?:localhost|127\\.0\\.0\\.1|\\[::1\\])(?::[0-9]{1,5})?/nile_test");
    private static final Pattern SCHEMA_GRANT = Pattern.compile(
            "GRANT [A-Z_, ]+ ON `nile\\\\_test`\\.\\* TO .+");

    @Bean(destroyMethod = "close")
    HikariDataSource dataSource(Environment environment) {
        String url = required(environment, "TEST_DB_URL");
        if (!TEST_URL.matcher(url).matches()) {
            throw new IllegalStateException("TEST_DB_URL must point directly to the local nile_test schema");
        }
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(url);
        dataSource.setUsername(required(environment, "TEST_DB_USERNAME"));
        dataSource.setPassword(required(environment, "TEST_DB_PASSWORD"));
        dataSource.setConnectionTimeout(5_000);
        try {
            verifyTarget(dataSource);
            return dataSource;
        } catch (RuntimeException failure) {
            dataSource.close();
            throw failure;
        }
    }

    @Bean
    FlywayMigrationStrategy migrateTestDatabase(DataSource dataSource) {
        return flyway -> {
            if (flyway.getConfiguration().getDataSource() != dataSource) {
                throw new IllegalStateException("Test Flyway must use the verified TEST_DB_* datasource");
            }
            verifyTarget(dataSource);
            flyway.migrate();
        };
    }

    private static String required(Environment environment, String key) {
        String value = environment.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Set " + key + " for the test profile");
        }
        return value;
    }

    private static void verifyTarget(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            try (var database = statement.executeQuery("SELECT DATABASE(), CURRENT_ROLE()")) {
                if (!database.next() || !"nile_test".equals(database.getString(1))
                        || !"NONE".equals(database.getString(2))) {
                    throw new IllegalStateException("Test connection must use nile_test without active roles");
                }
            }
            try (var grants = statement.executeQuery("SHOW GRANTS")) {
                boolean hasSchemaGrant = false;
                while (grants.next()) {
                    String grant = grants.getString(1);
                    if (grant.contains(" WITH GRANT OPTION")) {
                        throw unsafeAccount();
                    }
                    if (SCHEMA_GRANT.matcher(grant).matches()) {
                        hasSchemaGrant = true;
                    } else if (!grant.startsWith("GRANT USAGE ON *.* TO ")) {
                        throw unsafeAccount();
                    }
                }
                if (!hasSchemaGrant) {
                    throw unsafeAccount();
                }
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("Could not connect with TEST_DB_* or verify the nile_test account");
        }
    }

    private static IllegalStateException unsafeAccount() {
        return new IllegalStateException("TEST_DB_USERNAME must have grants only on the exact nile_test schema");
    }
}
