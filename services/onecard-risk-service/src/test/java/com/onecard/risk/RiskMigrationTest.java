package com.onecard.risk;

import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RiskMigrationTest {
    @Test
    void migratesOnceAndEnforcesNonnegativeLimitsAndUniqueOperation() {
        String url = "jdbc:h2:mem:risk_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL";
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource(url, "sa", "", true);
        try {
            Flyway flyway = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load();
            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(flyway.migrate().migrationsExecuted).isZero();
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            assertThatThrownBy(() -> jdbc.update("INSERT INTO risk_rule_version "
                    + "(version_id, account_single, account_daily, account_count, card_single, card_daily, "
                    + "card_count, actor_id, change_reason) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    1, -1, 100, 5, 10, 100, 5, "operator", "test")).isInstanceOf(RuntimeException.class);
            jdbc.update("INSERT INTO risk_rule_version "
                    + "(version_id, account_single, account_daily, account_count, card_single, card_daily, "
                    + "card_count, actor_id, change_reason) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    1, 10, 100, 5, 10, 100, 5, "operator", "test");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM risk_rule_version", Integer.class)).isEqualTo(1);
            assertThatThrownBy(() -> jdbc.update("INSERT INTO risk_rule_version "
                    + "(version_id, account_single, account_daily, account_count, card_single, card_daily, "
                    + "card_count, actor_id, change_reason) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    1, 10, 100, 5, 10, 100, 5, "operator", "test")).isInstanceOf(RuntimeException.class);
        } finally {
            dataSource.destroy();
        }
    }
}
