package com.nile.db;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TestDatabaseConfigurationTest {
    private final TestDatabaseConfiguration configuration = new TestDatabaseConfiguration();

    @Test
    void refusesProductionAndIndirectUrlsBeforeOpeningAConnection() {
        for (String url : new String[] {
                "jdbc:mysql://localhost:3306/nile",
                "jdbc:mysql://db.example.test:3306/nile_test",
                "jdbc:mysql://localhost:3306/nile_test?allowLoadLocalInfile=true"
        }) {
            var environment = new MockEnvironment().withProperty("TEST_DB_URL", url);
            assertThatThrownBy(() -> configuration.dataSource(environment))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("local nile_test schema");
        }
    }

    @Test
    void neverFallsBackToApplicationCredentials() {
        var environment = new MockEnvironment().withProperty("DB_URL", "jdbc:mysql://localhost:3306/nile");
        assertThatThrownBy(() -> configuration.dataSource(environment))
                .isInstanceOf(IllegalStateException.class).hasMessage("Set TEST_DB_URL for the test profile");
    }
}
